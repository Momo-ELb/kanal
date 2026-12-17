package be.elbejjati.filezz.app.quickshare

import be.elbejjati.filezz.app.util.tr

import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.ConnectionResponseFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.OfflineFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.OsInfo
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.PayloadTransferFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.V1Frame
import be.elbejjati.filezz.app.quickshare.proto.securegcm.UkeyProto.Ukey2Alert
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
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPair
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Récepteur Quick Share (Nearby Share) sur le Wi-Fi local : le téléphone qui partage est le « client »,
 * Filezz est le « serveur ». Une connexion par envoi, chacune dans son fil :
 * demande de connexion → UKEY2 → canal chiffré → clés « appairées » factices → présentation des fichiers →
 * accord de l'utilisateur → réception des morceaux → déconnexion.
 *
 * JVM pur (testé avec un vrai expéditeur dans `sharedTest`) ; l'annonce mDNS est faite côté Android.
 */
class QuickShareReceiver(
    /** Dossier où écrire les fichiers reçus (créé au besoin). */
    private val destination: () -> File,
    private val listener: Listener,
) {
    data class FileInfo(val name: String, val size: Long, val mime: String)

    /** Une demande d'envoi en attente de l'accord de l'utilisateur. */
    class Request internal constructor(
        val id: String,
        val sender: String,
        val senderType: Int,
        val files: List<FileInfo>,
        /** Texte ou lien partagé (pas de fichier) : son titre, tel qu'annoncé. */
        val text: String?,
        val isUrl: Boolean,
        val pin: String,
        private val onAnswer: (Boolean) -> Unit,
    ) {
        private val answered = AtomicBoolean(false)
        val totalSize: Long get() = files.sumOf { it.size }
        fun accept() { if (answered.compareAndSet(false, true)) onAnswer(true) }
        fun reject() { if (answered.compareAndSet(false, true)) onAnswer(false) }
    }

    interface Listener {
        fun onRequest(request: Request)
        fun onProgress(id: String, done: Long, total: Long, current: String) {}
        /** Tous les fichiers sont arrivés (ou le texte : [text] non nul). */
        fun onFinished(id: String, sender: String, files: List<File>, text: String?, isUrl: Boolean) {}
        /** Envoi interrompu, refusé ou annulé : [reason] lisible. */
        fun onEnded(id: String, sender: String?, reason: String) {}
    }

    private var server: ServerSocket? = null
    private val sessions = ConcurrentHashMap<String, Session>()
    @Volatile private var running = false

    val port: Int get() = server?.localPort ?: 0

    fun start(port: Int = 0) {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        server = s
        running = true
        Thread({
            while (running) {
                val sock = try { s.accept() } catch (_: IOException) { break }
                val session = Session(sock)
                sessions[session.id] = session
                Thread({ session.run() }, "filezz-quickshare-${session.id}").apply { isDaemon = true }.start()
            }
        }, "filezz-quickshare-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        sessions.values.forEach { it.close() }
        sessions.clear()
    }

    /** Annule un envoi en cours (bouton « Annuler »). */
    fun cancel(id: String) { sessions[id]?.cancelByUser() }

    // ---------------------------------------------------------------------------------------------

    private enum class State {
        INITIAL, GOT_REQUEST, SENT_SERVER_INIT, GOT_CLIENT_FINISH, SENT_CONNECTION_RESPONSE,
        SENT_PAIRED_RESULT, GOT_PAIRED_RESULT, WAITING_CONSENT, RECEIVING, DONE,
    }

    private class Incoming(val info: FileInfo, val target: File, val part: File) {
        var written = 0L
        var raf: RandomAccessFile? = null
        var complete = false
    }

    private inner class Session(private val sock: Socket) {
        val id: String = QsProtocol.randomEndpointId() + System.nanoTime().toString(36).takeLast(4)
        private val out: OutputStream = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
        @Volatile private var state = State.INITIAL
        private var sender: String? = null
        private var senderType = 0
        private var keyPair: KeyPair? = null
        private var clientInitRaw: ByteArray? = null
        private var serverInitRaw: ByteArray? = null
        private var commitment: ByteArray? = null
        private var channel: QsSecureChannel? = null
        private var pin = ""
        private val buffers = HashMap<Long, java.io.ByteArrayOutputStream>()
        private val files = LinkedHashMap<Long, Incoming>()
        private var textPayload: Long? = null
        private var textIsUrl = false
        private var totalBytes = 0L
        private var doneBytes = 0L
        private val closed = AtomicBoolean(false)
        @Volatile private var endReason: String? = null
        @Volatile private var finished = false

        fun run() {
            try {
                sock.soTimeout = 45_000
                sock.tcpNoDelay = true
                val input = BufferedInputStream(sock.getInputStream(), 256 * 1024)
                while (!closed.get()) {
                    val frame = QsProtocol.readFrame(input)
                    handle(frame)
                }
            } catch (e: Exception) {
                if (!finished && endReason == null) endReason = if (state == State.RECEIVING) tr("Envoi interrompu") else tr("Connexion interrompue")
            } finally {
                close()
            }
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { sock.close() }
            sessions.remove(id)
            if (!finished) {
                files.values.forEach { f -> runCatching { f.raf?.close() }; f.part.delete() }
                listener.onEnded(id, sender, endReason ?: tr("Connexion fermée"))
            }
        }

        fun cancelByUser() {
            endReason = tr("Annulé")
            runCatching {
                send(QsProtocol.sharing(Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.CANCEL)))
                sendOffline(QsProtocol.disconnection())
            }
            close()
        }

        @Synchronized private fun sendRaw(b: ByteArray) = QsProtocol.writeFrame(out, b)

        private fun sendOffline(f: OfflineFrame) {
            val c = channel
            synchronized(this) { QsProtocol.writeFrame(out, c?.seal(f) ?: f.toByteArray()) }
        }

        /** Un message de partage, dans une charge « bytes » chiffrée. */
        private fun send(frame: Protocol.Frame) {
            QsProtocol.bytesPayload(frame.toByteArray(), QsCrypto.random.nextLong()).forEach { sendOffline(it) }
        }

        private fun alert(type: Ukey2Alert.AlertType): Nothing {
            runCatching {
                sendRaw(Ukey2Message.newBuilder().setMessageType(Ukey2Message.Type.ALERT)
                    .setMessageData(Ukey2Alert.newBuilder().setType(type).build().toByteString()).build().toByteArray())
            }
            endReason = tr("Échange de clés refusé")
            throw IOException(tr("UKEY2 : %1\$s", type))
        }

        private fun handle(raw: ByteArray) {
            when (state) {
                State.INITIAL -> {
                    val f = OfflineFrame.parseFrom(raw)
                    if (f.v1.type != V1Frame.FrameType.CONNECTION_REQUEST || !f.v1.connectionRequest.hasEndpointInfo()) throw IOException(tr("Demande de connexion attendue"))
                    val ep = QsProtocol.parseEndpointInfo(f.v1.connectionRequest.endpointInfo.toByteArray())
                    sender = ep.name
                    senderType = ep.deviceType
                    state = State.GOT_REQUEST
                }
                State.GOT_REQUEST -> {
                    val m = Ukey2Message.parseFrom(raw)
                    if (m.messageType != Ukey2Message.Type.CLIENT_INIT) alert(Ukey2Alert.AlertType.BAD_MESSAGE_TYPE)
                    val init = runCatching { Ukey2ClientInit.parseFrom(m.messageData) }.getOrElse { alert(Ukey2Alert.AlertType.BAD_MESSAGE_DATA) }
                    if (init.version != 1) alert(Ukey2Alert.AlertType.BAD_VERSION)
                    if (init.random.size() != 32) alert(Ukey2Alert.AlertType.BAD_RANDOM)
                    val c = init.cipherCommitmentsList.firstOrNull { it.handshakeCipher == Ukey2HandshakeCipher.P256_SHA512 }
                        ?: alert(Ukey2Alert.AlertType.BAD_HANDSHAKE_CIPHER)
                    if (init.nextProtocol != "AES_256_CBC-HMAC_SHA256") alert(Ukey2Alert.AlertType.BAD_NEXT_PROTOCOL)
                    commitment = c.commitment.toByteArray()
                    clientInitRaw = raw
                    val kp = QsCrypto.newKeyPair()
                    keyPair = kp
                    val serverInit = Ukey2ServerInit.newBuilder()
                        .setVersion(1)
                        .setRandom(ByteString.copyFrom(QsCrypto.randomBytes(32)))
                        .setHandshakeCipher(Ukey2HandshakeCipher.P256_SHA512)
                        .setPublicKey(QsCrypto.encodePublicKey(kp.public as ECPublicKey).toByteString())
                        .build()
                    val msg = Ukey2Message.newBuilder().setMessageType(Ukey2Message.Type.SERVER_INIT).setMessageData(serverInit.toByteString()).build().toByteArray()
                    serverInitRaw = msg
                    sendRaw(msg)
                    state = State.SENT_SERVER_INIT
                }
                State.SENT_SERVER_INIT -> {
                    val m = Ukey2Message.parseFrom(raw)
                    if (m.messageType != Ukey2Message.Type.CLIENT_FINISH) throw IOException(tr("UKEY2 : fin attendue"))
                    // L'expéditeur s'était engagé sur ce message : SHA-512 du message entier.
                    if (!MessageDigest.isEqual(QsCrypto.sha512(raw), commitment)) { endReason = tr("Échange de clés refusé"); throw IOException(tr("UKEY2 : engagement non tenu")) }
                    val finish = Ukey2ClientFinished.parseFrom(m.messageData)
                    val peer = QsCrypto.decodePublicKey(GenericPublicKey.parseFrom(finish.publicKey))
                    val secret = QsCrypto.sharedSecret(keyPair!!, peer)
                    val keys = QsCrypto.deriveKeys(secret, clientInitRaw!!, serverInitRaw!!, server = true)
                    pin = keys.pin
                    pendingKeys = keys
                    state = State.GOT_CLIENT_FINISH
                }
                State.GOT_CLIENT_FINISH -> {
                    val f = OfflineFrame.parseFrom(raw)
                    if (f.v1.type != V1Frame.FrameType.CONNECTION_RESPONSE) throw IOException(tr("Réponse de connexion attendue"))
                    if (f.v1.connectionResponse.response == ConnectionResponseFrame.ResponseStatus.REJECT) { endReason = tr("Envoi annulé"); throw IOException(tr("Refusé par l’expéditeur")) }
                    sendRaw(
                        QsProtocol.offline(
                            V1Frame.newBuilder().setType(V1Frame.FrameType.CONNECTION_RESPONSE).setConnectionResponse(
                                ConnectionResponseFrame.newBuilder().setResponse(ConnectionResponseFrame.ResponseStatus.ACCEPT).setStatus(0)
                                    .setOsInfo(OsInfo.newBuilder().setType(OsInfo.OsType.ANDROID)),
                            ),
                        ).toByteArray(),
                    )
                    channel = QsSecureChannel(pendingKeys!!)
                    // Clés « appairées » : réservées aux contacts Google ; des octets aléatoires suffisent.
                    send(
                        QsProtocol.sharing(
                            Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.PAIRED_KEY_ENCRYPTION).setPairedKeyEncryption(
                                Protocol.PairedKeyEncryptionFrame.newBuilder()
                                    .setSecretIdHash(ByteString.copyFrom(QsCrypto.randomBytes(6)))
                                    .setSignedData(ByteString.copyFrom(QsCrypto.randomBytes(72))),
                            ),
                        ),
                    )
                    state = State.SENT_CONNECTION_RESPONSE
                }
                else -> secure(channel!!.open(raw))
            }
        }

        private var pendingKeys: QsCrypto.Keys? = null

        private fun secure(f: OfflineFrame) {
            when (f.v1.type) {
                V1Frame.FrameType.KEEP_ALIVE -> sendOffline(QsProtocol.keepAlive(ack = true))
                V1Frame.FrameType.DISCONNECTION -> {
                    if (state != State.DONE && endReason == null) endReason = if (state == State.RECEIVING) tr("Envoi interrompu par l’expéditeur") else tr("Envoi annulé")
                    close()
                }
                V1Frame.FrameType.PAYLOAD_TRANSFER -> payload(f.v1.payloadTransfer)
                else -> Unit // négociation de débit, etc. : ignorées (on reste sur le Wi-Fi local)
            }
        }

        private fun payload(t: PayloadTransferFrame) {
            if (t.packetType == PayloadTransferFrame.PacketType.CONTROL) return
            val h = t.payloadHeader
            val c = t.payloadChunk
            when (h.type) {
                PayloadTransferFrame.PayloadHeader.PayloadType.BYTES -> {
                    if (h.totalSize > QsProtocol.MAX_FRAME) throw IOException(tr("Message trop grand"))
                    val buf = buffers.getOrPut(h.id) { java.io.ByteArrayOutputStream() }
                    if (c.offset != buf.size().toLong()) throw IOException(tr("Morceau inattendu"))
                    if (c.hasBody()) buf.write(c.body.toByteArray())
                    if (c.flags and 1 == 1) {
                        buffers.remove(h.id)
                        val data = buf.toByteArray()
                        if (h.id == textPayload) text(data) else sharingFrame(Protocol.Frame.parseFrom(data))
                    }
                }
                PayloadTransferFrame.PayloadHeader.PayloadType.FILE -> fileChunk(h.id, c)
                else -> Unit
            }
        }

        private fun sharingFrame(frame: Protocol.Frame) {
            val v1 = frame.v1
            if (v1.type == Protocol.V1Frame.FrameType.CANCEL) {
                endReason = tr("Envoi annulé par l’expéditeur")
                sendOffline(QsProtocol.disconnection())
                close()
                return
            }
            when (state) {
                State.SENT_CONNECTION_RESPONSE -> if (v1.type == Protocol.V1Frame.FrameType.PAIRED_KEY_ENCRYPTION) {
                    send(
                        QsProtocol.sharing(
                            Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.PAIRED_KEY_RESULT)
                                .setPairedKeyResult(Protocol.PairedKeyResultFrame.newBuilder().setStatus(Protocol.PairedKeyResultFrame.Status.UNABLE)),
                        ),
                    )
                    state = State.SENT_PAIRED_RESULT
                }
                State.SENT_PAIRED_RESULT -> if (v1.type == Protocol.V1Frame.FrameType.PAIRED_KEY_RESULT) state = State.GOT_PAIRED_RESULT
                State.GOT_PAIRED_RESULT -> if (v1.type == Protocol.V1Frame.FrameType.INTRODUCTION) introduction(v1.introduction)
                else -> Unit
            }
        }

        private fun respond(status: Protocol.ConnectionResponseFrame.Status) = send(
            QsProtocol.sharing(
                Protocol.V1Frame.newBuilder().setType(Protocol.V1Frame.FrameType.RESPONSE)
                    .setConnectionResponse(Protocol.ConnectionResponseFrame.newBuilder().setStatus(status)),
            ),
        )

        private fun refuse(status: Protocol.ConnectionResponseFrame.Status, reason: String) {
            endReason = reason
            runCatching { respond(status); sendOffline(QsProtocol.disconnection()) }
            close()
        }

        private fun introduction(intro: Protocol.IntroductionFrame) {
            val dir = destination().apply { mkdirs() }
            val metas = intro.fileMetadataList
            val texts = intro.textMetadataList
            val name = sender ?: tr("Appareil")
            state = State.WAITING_CONSENT
            when {
                metas.isNotEmpty() -> {
                    val infos = metas.map { FileInfo(safeName(it.name), it.size, it.mimeType) }
                    totalBytes = infos.sumOf { it.size }
                    if (totalBytes > dir.usableSpace) { refuse(Protocol.ConnectionResponseFrame.Status.NOT_ENOUGH_SPACE, tr("Pas assez de place")); return }
                    val reserved = HashSet<String>()
                    metas.forEachIndexed { i, m ->
                        val target = unique(dir, infos[i].name, reserved)
                        reserved += target.name
                        files[m.payloadId] = Incoming(infos[i], target, File(dir, ".${target.name}.filezz-part"))
                    }
                    ask(Request(id, name, senderType, infos, null, false, pin) { ok -> answer(ok) })
                }
                texts.size == 1 && (texts[0].type == Protocol.TextMetadata.Type.TEXT || texts[0].type == Protocol.TextMetadata.Type.URL) -> {
                    val t = texts[0]
                    textPayload = t.payloadId
                    textIsUrl = t.type == Protocol.TextMetadata.Type.URL
                    ask(Request(id, name, senderType, emptyList(), t.textTitle, textIsUrl, pin) { ok -> answer(ok) })
                }
                else -> refuse(Protocol.ConnectionResponseFrame.Status.UNSUPPORTED_ATTACHMENT_TYPE, tr("Contenu non pris en charge (Wi-Fi, appli…)"))
            }
        }

        private fun ask(r: Request) = runCatching { listener.onRequest(r) }.onFailure { r.reject() }

        private fun answer(ok: Boolean) {
            if (closed.get()) return
            if (!ok) { refuse(Protocol.ConnectionResponseFrame.Status.REJECT, tr("Refusé")); return }
            try {
                files.values.forEach { f -> f.raf = RandomAccessFile(f.part, "rw").apply { setLength(0) } }
                state = State.RECEIVING
                respond(Protocol.ConnectionResponseFrame.Status.ACCEPT)
            } catch (e: Exception) {
                endReason = tr("Écriture impossible : %1\$s", e.message)
                close()
            }
        }

        private fun fileChunk(payloadId: Long, c: PayloadTransferFrame.PayloadChunk) {
            if (state != State.RECEIVING) throw IOException(tr("Fichier reçu sans accord"))
            val f = files[payloadId] ?: throw IOException(tr("Fichier inconnu : %1\$s", payloadId))
            if (f.complete) return
            if (c.offset != f.written) throw IOException(tr("Morceau à la mauvaise place dans %1\$s", f.info.name))
            val body = if (c.hasBody()) c.body.toByteArray() else ByteArray(0)
            if (f.written + body.size > f.info.size) throw IOException(tr("%1\$s plus grand qu’annoncé", f.info.name))
            if (body.isNotEmpty()) {
                f.raf!!.write(body)
                f.written += body.size
                doneBytes += body.size
                listener.onProgress(id, doneBytes, totalBytes, f.info.name)
            }
            if (c.flags and 1 == 1) {
                f.raf?.close()
                f.raf = null
                if (!f.part.renameTo(f.target)) throw IOException(tr("Enregistrement impossible : %1\$s", f.info.name))
                f.complete = true
                if (files.values.all { it.complete }) {
                    finished = true
                    state = State.DONE
                    listener.onFinished(id, sender ?: tr("Appareil"), files.values.map { it.target }, null, false)
                    runCatching { sendOffline(QsProtocol.disconnection()) }
                    close()
                }
            }
        }

        private fun text(data: ByteArray) {
            if (state != State.RECEIVING) throw IOException(tr("Texte reçu sans accord"))
            val s = String(data, Charsets.UTF_8)
            finished = true
            state = State.DONE
            val dir = destination().apply { mkdirs() }
            val saved = if (textIsUrl) null else {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.FRANCE).format(Date())
                unique(dir, tr("Texte reçu %1\$s.txt", stamp), emptySet()).apply { writeText(s) }
            }
            listener.onFinished(id, sender ?: tr("Appareil"), listOfNotNull(saved), s, textIsUrl)
            runCatching { sendOffline(QsProtocol.disconnection()) }
            close()
        }
    }

    companion object {
        /** Nom de fichier sûr : pas de dossier, pas de caractère nul, pas de nom vide. */
        fun safeName(name: String): String {
            val n = name.replace('\\', '/').substringAfterLast('/').replace("\u0000", "").trim()
            return if (n.isEmpty() || n == "." || n == "..") "fichier" else n.take(200)
        }

        /** « nom.ext », sinon « nom (2).ext », « (3) »… (ni sur le disque, ni déjà réservé dans cet envoi). */
        fun unique(dir: File, name: String, reserved: Set<String>): File {
            fun free(n: String) = n !in reserved && !File(dir, n).exists()
            if (free(name)) return File(dir, name)
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var i = 2
            while (!free("$base ($i)$ext")) i++
            return File(dir, "$base ($i)$ext")
        }
    }
}
