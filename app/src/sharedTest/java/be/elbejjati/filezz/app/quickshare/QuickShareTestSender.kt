package be.elbejjati.filezz.app.quickshare

import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.ConnectionRequestFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.ConnectionResponseFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.OfflineFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.OsInfo
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.PayloadTransferFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.V1Frame
import be.elbejjati.filezz.app.quickshare.proto.securegcm.UkeyProto.Ukey2ClientFinished
import be.elbejjati.filezz.app.quickshare.proto.securegcm.UkeyProto.Ukey2ClientInit
import be.elbejjati.filezz.app.quickshare.proto.securegcm.UkeyProto.Ukey2HandshakeCipher
import be.elbejjati.filezz.app.quickshare.proto.securegcm.UkeyProto.Ukey2Message
import be.elbejjati.filezz.app.quickshare.proto.securegcm.UkeyProto.Ukey2ServerInit
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.GenericPublicKey
import be.elbejjati.filezz.app.quickshare.proto.sharing.Protocol
import com.google.protobuf.ByteString
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.security.interfaces.ECPublicKey

/**
 * Expéditeur Quick Share pour les tests : fait ce que fait le partage d'Android (côté « client »),
 * en suivant la description du protocole, pour exercer le vrai récepteur de Filezz.
 */
class QuickShareTestSender(
    private val host: String,
    private val port: Int,
    private val name: String = "Pixel de test",
    private val chunkSize: Int = 256 * 1024,
) {
    class Item(val name: String, val data: ByteArray, val mime: String = "application/octet-stream")

    data class Result(val pin: String, val status: Protocol.ConnectionResponseFrame.Status?, val disconnected: Boolean, val keepAliveAcked: Boolean)

    private lateinit var sock: Socket
    private lateinit var input: InputStream
    private lateinit var out: BufferedOutputStream
    private var channel: QsSecureChannel? = null
    private val bytesBuffers = HashMap<Long, java.io.ByteArrayOutputStream>()
    var keepAliveAcked = false
        private set
    var disconnected = false
        private set
    lateinit var pin: String
        private set

    private fun write(b: ByteArray) = QsProtocol.writeFrame(out, b)
    private fun sendOffline(f: OfflineFrame) = write(channel?.seal(f) ?: f.toByteArray())
    private fun send(frame: Protocol.Frame) = QsProtocol.bytesPayload(frame.toByteArray(), QsCrypto.random.nextLong()).forEach { sendOffline(it) }

    /** Prochain message de partage (en sautant les keep-alive). */
    private fun nextSharing(): Protocol.Frame {
        while (true) {
            val f = channel!!.open(QsProtocol.readFrame(input))
            when (f.v1.type) {
                V1Frame.FrameType.KEEP_ALIVE -> { if (f.v1.keepAlive.ack) keepAliveAcked = true }
                V1Frame.FrameType.DISCONNECTION -> { disconnected = true; throw IOException("Déconnecté par le récepteur") }
                V1Frame.FrameType.PAYLOAD_TRANSFER -> {
                    val t = f.v1.payloadTransfer
                    val buf = bytesBuffers.getOrPut(t.payloadHeader.id) { java.io.ByteArrayOutputStream() }
                    if (t.payloadChunk.hasBody()) buf.write(t.payloadChunk.body.toByteArray())
                    if (t.payloadChunk.flags and 1 == 1) {
                        bytesBuffers.remove(t.payloadHeader.id)
                        return Protocol.Frame.parseFrom(buf.toByteArray())
                    }
                }
                else -> Unit
            }
        }
    }

    /** Connexion, UKEY2, canal chiffré et clés « appairées ». [badCommitment] : triche sur l'engagement. */
    fun connect(badCommitment: Boolean = false) {
        sock = Socket(host, port).apply { soTimeout = 30_000; tcpNoDelay = true }
        input = BufferedInputStream(sock.getInputStream())
        out = BufferedOutputStream(sock.getOutputStream())

        write(
            QsProtocol.offline(
                V1Frame.newBuilder().setType(V1Frame.FrameType.CONNECTION_REQUEST).setConnectionRequest(
                    ConnectionRequestFrame.newBuilder()
                        .setEndpointId(QsProtocol.randomEndpointId())
                        .setEndpointName(name)
                        .setEndpointInfo(ByteString.copyFrom(QsProtocol.endpointInfo(name, QsProtocol.TYPE_PHONE)))
                        .addMediums(ConnectionRequestFrame.Medium.WIFI_LAN),
                ),
            ).toByteArray(),
        )

        val kp = QsCrypto.newKeyPair()
        val finish = Ukey2Message.newBuilder().setMessageType(Ukey2Message.Type.CLIENT_FINISH).setMessageData(
            Ukey2ClientFinished.newBuilder().setPublicKey(QsCrypto.encodePublicKey(kp.public as ECPublicKey).toByteString()).build().toByteString(),
        ).build().toByteArray()
        val commitment = QsCrypto.sha512(if (badCommitment) finish + byteArrayOf(1) else finish)
        val clientInit = Ukey2Message.newBuilder().setMessageType(Ukey2Message.Type.CLIENT_INIT).setMessageData(
            Ukey2ClientInit.newBuilder()
                .setVersion(1)
                .setRandom(ByteString.copyFrom(QsCrypto.randomBytes(32)))
                .addCipherCommitments(
                    Ukey2ClientInit.CipherCommitment.newBuilder().setHandshakeCipher(Ukey2HandshakeCipher.P256_SHA512).setCommitment(ByteString.copyFrom(commitment)),
                )
                .setNextProtocol("AES_256_CBC-HMAC_SHA256")
                .build().toByteString(),
        ).build().toByteArray()
        write(clientInit)

        val serverInitRaw = QsProtocol.readFrame(input)
        val serverMsg = Ukey2Message.parseFrom(serverInitRaw)
        if (serverMsg.messageType != Ukey2Message.Type.SERVER_INIT) throw IOException("ServerInit attendu, reçu ${serverMsg.messageType}")
        val serverInit = Ukey2ServerInit.parseFrom(serverMsg.messageData)
        val serverKey = QsCrypto.decodePublicKey(GenericPublicKey.parseFrom(serverInit.publicKey))
        write(finish)

        val keys = QsCrypto.deriveKeys(QsCrypto.sharedSecret(kp, serverKey), clientInit, serverInitRaw, server = false)
        pin = keys.pin

        write(
            QsProtocol.offline(
                V1Frame.newBuilder().setType(V1Frame.FrameType.CONNECTION_RESPONSE).setConnectionResponse(
                    ConnectionResponseFrame.newBuilder().setResponse(ConnectionResponseFrame.ResponseStatus.ACCEPT)
                        .setOsInfo(OsInfo.newBuilder().setType(OsInfo.OsType.ANDROID)),
                ),
            ).toByteArray(),
        )
        val resp = OfflineFrame.parseFrom(QsProtocol.readFrame(input))
        if (resp.v1.type != V1Frame.FrameType.CONNECTION_RESPONSE || resp.v1.connectionResponse.response != ConnectionResponseFrame.ResponseStatus.ACCEPT) {
            throw IOException("Réponse de connexion attendue")
        }
        channel = QsSecureChannel(keys)

        val pke = nextSharing()
        if (pke.v1.type != Protocol.V1Frame.FrameType.PAIRED_KEY_ENCRYPTION) throw IOException("PairedKeyEncryption attendu")
        send(
            QsProtocol.sharing(
                Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.PAIRED_KEY_ENCRYPTION).setPairedKeyEncryption(
                    Protocol.PairedKeyEncryptionFrame.newBuilder().setSecretIdHash(ByteString.copyFrom(QsCrypto.randomBytes(6)))
                        .setSignedData(ByteString.copyFrom(QsCrypto.randomBytes(72))),
                ),
            ),
        )
        val pkr = nextSharing()
        if (pkr.v1.type != Protocol.V1Frame.FrameType.PAIRED_KEY_RESULT) throw IOException("PairedKeyResult attendu")
        send(
            QsProtocol.sharing(
                Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.PAIRED_KEY_RESULT)
                    .setPairedKeyResult(Protocol.PairedKeyResultFrame.newBuilder().setStatus(Protocol.PairedKeyResultFrame.Status.UNABLE)),
            ),
        )
    }

    fun keepAlive() = sendOffline(QsProtocol.keepAlive(ack = false))

    /** Présente les fichiers, attend la réponse de l'utilisateur, puis envoie (si accepté). [cancelAfter] : annule après n octets. */
    fun sendFiles(items: List<Item>, cancelAfter: Long? = null): Result {
        val ids = items.map { QsCrypto.random.nextLong() }
        val intro = Protocol.IntroductionFrame.newBuilder()
        items.forEachIndexed { i, it ->
            intro.addFileMetadata(
                Protocol.FileMetadata.newBuilder().setName(it.name).setSize(it.data.size.toLong()).setMimeType(it.mime)
                    .setPayloadId(ids[i]).setId(QsCrypto.random.nextLong()).setType(Protocol.FileMetadata.Type.UNKNOWN),
            )
        }
        send(QsProtocol.sharing(Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.INTRODUCTION).setIntroduction(intro)))
        keepAlive()
        val answer = try { nextSharing() } catch (e: IOException) { return Result(pin, null, disconnected, keepAliveAcked) }
        val status = answer.v1.connectionResponse.status
        if (answer.v1.type != Protocol.V1Frame.FrameType.RESPONSE || status != Protocol.ConnectionResponseFrame.Status.ACCEPT) {
            drain()
            return Result(pin, status, disconnected, keepAliveAcked)
        }
        var sent = 0L
        items.forEachIndexed { i, item ->
            var offset = 0
            while (offset < item.data.size) {
                val n = minOf(chunkSize, item.data.size - offset)
                fileChunk(ids[i], item.data.size.toLong(), offset.toLong(), item.data.copyOfRange(offset, offset + n), last = false)
                offset += n
                sent += n
                if (cancelAfter != null && sent >= cancelAfter) {
                    send(QsProtocol.sharing(Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.CANCEL)))
                    drain()
                    return Result(pin, status, disconnected, keepAliveAcked)
                }
            }
            fileChunk(ids[i], item.data.size.toLong(), item.data.size.toLong(), null, last = true)
        }
        drain()
        return Result(pin, status, disconnected, keepAliveAcked)
    }

    /** Partage d'un texte ou d'un lien. */
    fun sendText(text: String, url: Boolean = false): Result {
        val id = QsCrypto.random.nextLong()
        val data = text.toByteArray()
        send(
            QsProtocol.sharing(
                Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.INTRODUCTION).setIntroduction(
                    Protocol.IntroductionFrame.newBuilder().addTextMetadata(
                        Protocol.TextMetadata.newBuilder().setTextTitle(text.take(40)).setPayloadId(id).setSize(data.size.toLong())
                            .setType(if (url) Protocol.TextMetadata.Type.URL else Protocol.TextMetadata.Type.TEXT),
                    ),
                ),
            ),
        )
        val answer = nextSharing()
        val status = answer.v1.connectionResponse.status
        if (status == Protocol.ConnectionResponseFrame.Status.ACCEPT) QsProtocol.bytesPayload(data, id).forEach { sendOffline(it) }
        drain()
        return Result(pin, status, disconnected, keepAliveAcked)
    }

    private fun fileChunk(id: Long, total: Long, offset: Long, body: ByteArray?, last: Boolean) {
        val chunk = PayloadTransferFrame.PayloadChunk.newBuilder().setOffset(offset).setFlags(if (last) 1 else 0)
        if (body != null) chunk.setBody(ByteString.copyFrom(body))
        sendOffline(
            QsProtocol.offline(
                V1Frame.newBuilder().setType(V1Frame.FrameType.PAYLOAD_TRANSFER).setPayloadTransfer(
                    PayloadTransferFrame.newBuilder().setPacketType(PayloadTransferFrame.PacketType.DATA)
                        .setPayloadHeader(PayloadTransferFrame.PayloadHeader.newBuilder().setId(id).setType(PayloadTransferFrame.PayloadHeader.PayloadType.FILE).setTotalSize(total))
                        .setPayloadChunk(chunk),
                ),
            ),
        )
    }

    /** Lit jusqu'à la déconnexion du récepteur (ou la fermeture du socket). */
    private fun drain() {
        try {
            while (true) {
                val f = channel!!.open(QsProtocol.readFrame(input))
                if (f.v1.type == V1Frame.FrameType.KEEP_ALIVE && f.v1.keepAlive.ack) keepAliveAcked = true
                if (f.v1.type == V1Frame.FrameType.DISCONNECTION) { disconnected = true; break }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { sock.close() }
        }
    }

    fun close() = runCatching { sock.close() }
}
