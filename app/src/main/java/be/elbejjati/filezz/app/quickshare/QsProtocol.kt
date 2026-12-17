package be.elbejjati.filezz.app.quickshare

import be.elbejjati.filezz.app.util.tr

import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.DisconnectionFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.KeepAliveFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.OfflineFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.PayloadTransferFrame
import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.V1Frame
import be.elbejjati.filezz.app.quickshare.proto.sharing.Protocol
import com.google.protobuf.ByteString
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/** Constantes et formats de Quick Share sur le Wi-Fi local (mDNS + TCP). */
object QsProtocol {
    /** Type de service mDNS : les 6 premiers octets de SHA256("NearbySharing"). */
    const val SERVICE_TYPE = "_FC9F5ED42C8A._tcp"
    private val SERVICE_ID = byteArrayOf(0xFC.toByte(), 0x9F.toByte(), 0x5E)
    const val MAX_FRAME = 5 * 1024 * 1024

    // Types d'appareil de l'« endpoint info » (choix de l'icône chez l'expéditeur).
    const val TYPE_UNKNOWN = 0
    const val TYPE_PHONE = 1
    const val TYPE_TABLET = 2
    const val TYPE_LAPTOP = 3

    private val b64 = Base64.getUrlEncoder().withoutPadding()

    fun randomEndpointId(): String {
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        return (0 until 4).map { alphabet[QsCrypto.random.nextInt(alphabet.length)] }.joinToString("")
    }

    /** Nom du service mDNS : 0x23, identifiant à 4 caractères, FC 9F 5E, 00 00 — en base64 « URL ». */
    fun serviceName(endpointId: String): String {
        val id = endpointId.toByteArray(Charsets.US_ASCII)
        require(id.size == 4)
        return b64.encodeToString(byteArrayOf(0x23) + id + SERVICE_ID + byteArrayOf(0, 0))
    }

    fun endpointIdOf(serviceName: String): String? = runCatching {
        val b = Base64.getUrlDecoder().decode(serviceName)
        if (b.size < 10 || b[0] != 0x23.toByte() || !b.copyOfRange(5, 8).contentEquals(SERVICE_ID)) null
        else String(b, 1, 4, Charsets.US_ASCII)
    }.getOrNull()

    /** « Endpoint info » : type d'appareil, 16 octets aléatoires, nom visible (UTF-8, 1 octet de longueur). */
    fun endpointInfo(name: String, deviceType: Int): ByteArray {
        var n = name.toByteArray(Charsets.UTF_8)
        if (n.size > 255) n = n.copyOf(255)
        return byteArrayOf(((deviceType and 7) shl 1).toByte()) + QsCrypto.randomBytes(16) + byteArrayOf(n.size.toByte()) + n
    }

    fun endpointInfoTxt(name: String, deviceType: Int): String = b64.encodeToString(endpointInfo(name, deviceType))

    data class Endpoint(val name: String, val deviceType: Int)

    fun parseEndpointInfo(b: ByteArray): Endpoint {
        if (b.size < 18) throw IOException(tr("Informations de l’appareil trop courtes"))
        val type = (b[0].toInt() shr 1) and 7
        val hidden = (b[0].toInt() shr 4) and 1 == 1
        if (hidden) return Endpoint(tr("Appareil"), type)
        val len = b[17].toInt() and 0xFF
        if (b.size < 18 + len) throw IOException(tr("Nom de l’appareil tronqué"))
        return Endpoint(String(b, 18, len, Charsets.UTF_8), type)
    }

    // --- Trames TCP : longueur sur 4 octets, puis le message ---------------------------------

    fun readFrame(input: InputStream): ByteArray {
        val d = DataInputStream(input)
        val len = try { d.readInt() } catch (e: EOFException) { throw EOFException(tr("Connexion fermée")) }
        if (len < 0 || len > MAX_FRAME) throw IOException(tr("Trame de taille inattendue : %1\$s", len))
        val buf = ByteArray(len)
        d.readFully(buf)
        return buf
    }

    fun writeFrame(out: OutputStream, data: ByteArray) {
        val n = data.size
        out.write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
        out.write(data)
        out.flush()
    }

    // --- Trames de contrôle ---------------------------------------------------------------------

    fun offline(v1: V1Frame.Builder): OfflineFrame = OfflineFrame.newBuilder().setVersion(OfflineFrame.Version.V1).setV1(v1).build()

    fun keepAlive(ack: Boolean): OfflineFrame =
        offline(V1Frame.newBuilder().setType(V1Frame.FrameType.KEEP_ALIVE).setKeepAlive(KeepAliveFrame.newBuilder().setAck(ack)))

    fun disconnection(): OfflineFrame =
        offline(V1Frame.newBuilder().setType(V1Frame.FrameType.DISCONNECTION).setDisconnection(DisconnectionFrame.newBuilder()))

    /** Un message « bytes » du protocole de partage : le contenu, puis un morceau vide marqué « dernier ». */
    fun bytesPayload(data: ByteArray, id: Long): List<OfflineFrame> {
        fun frame(offset: Long, flags: Int, body: ByteArray?): OfflineFrame {
            val chunk = PayloadTransferFrame.PayloadChunk.newBuilder().setOffset(offset).setFlags(flags)
            if (body != null) chunk.setBody(ByteString.copyFrom(body))
            val t = PayloadTransferFrame.newBuilder()
                .setPacketType(PayloadTransferFrame.PacketType.DATA)
                .setPayloadHeader(
                    PayloadTransferFrame.PayloadHeader.newBuilder().setId(id).setType(PayloadTransferFrame.PayloadHeader.PayloadType.BYTES)
                        .setTotalSize(data.size.toLong()).setIsSensitive(false),
                )
                .setPayloadChunk(chunk)
            return offline(V1Frame.newBuilder().setType(V1Frame.FrameType.PAYLOAD_TRANSFER).setPayloadTransfer(t))
        }
        return listOf(frame(0, 0, data), frame(data.size.toLong(), 1, null))
    }

    fun sharing(v1: Protocol.V1Frame.Builder): Protocol.Frame = Protocol.Frame.newBuilder().setVersion(Protocol.Frame.Version.V1).setV1(v1).build()
}
