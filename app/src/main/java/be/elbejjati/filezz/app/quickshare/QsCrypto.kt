package be.elbejjati.filezz.app.quickshare

import be.elbejjati.filezz.app.util.tr

import be.elbejjati.filezz.app.quickshare.proto.connections.OfflineWireFormatsProto.OfflineFrame
import be.elbejjati.filezz.app.quickshare.proto.securegcm.DeviceToDeviceMessagesProto.DeviceToDeviceMessage
import be.elbejjati.filezz.app.quickshare.proto.securegcm.SecureGcmProto.GcmMetadata
import be.elbejjati.filezz.app.quickshare.proto.securegcm.SecureGcmProto.Type as GcmType
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.EcP256PublicKey
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.EncScheme
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.GenericPublicKey
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.Header
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.HeaderAndBody
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.PublicKeyType
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.SecureMessage
import be.elbejjati.filezz.app.quickshare.proto.securemessage.SecureMessageProto.SigScheme
import com.google.protobuf.ByteString
import java.io.IOException
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographie de Quick Share (Nearby Share) : UKEY2 sur P-256, HKDF-SHA256, SecureMessage
 * (AES-256-CBC + HMAC-SHA256) et code à 4 chiffres. Décrit dans PROTOCOL.md de NearDrop et dans UKEY2 de Google.
 */
object QsCrypto {
    val random = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
    fun sha512(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(b)

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    /** HKDF-SHA256 (RFC 5869) : extraction puis expansion. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = java.io.ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < length) {
            t = hmacSha256(prk, t + info + byteArrayOf(i.toByte()))
            out.write(t)
            i++
        }
        return out.toByteArray().copyOf(length)
    }

    /** SHA256("D2D") et SHA256("SecureMessage"), les sels fixes du protocole. */
    val D2D_SALT: ByteArray = sha256("D2D".toByteArray())
    val SECURE_MESSAGE_SALT: ByteArray = sha256("SecureMessage".toByteArray())

    /** Le code à 4 chiffres affiché des deux côtés, calculé depuis la clé d'authentification UKEY2. */
    fun pin(authKey: ByteArray): String {
        var hash = 0
        var multiplier = 1
        for (b in authKey) {
            hash = (hash + b.toInt() * multiplier) % 9973
            multiplier = (multiplier * 31) % 9973
        }
        return "%04d".format(kotlin.math.abs(hash))
    }

    // --- P-256 -----------------------------------------------------------------------------------

    private val p256: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
    }

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    /** Clé publique au format UKEY2 : x et y en entiers signés (comme BigInteger.toByteArray()). */
    fun encodePublicKey(k: ECPublicKey): GenericPublicKey = GenericPublicKey.newBuilder()
        .setType(PublicKeyType.EC_P256)
        .setEcP256PublicKey(
            EcP256PublicKey.newBuilder()
                .setX(ByteString.copyFrom(k.w.affineX.toByteArray()))
                .setY(ByteString.copyFrom(k.w.affineY.toByteArray())),
        )
        .build()

    fun decodePublicKey(g: GenericPublicKey): ECPublicKey {
        if (!g.hasEcP256PublicKey()) throw IOException(tr("Clé publique absente"))
        val x = BigInteger(1, g.ecP256PublicKey.x.toByteArray().takeLast(32).toByteArray())
        val y = BigInteger(1, g.ecP256PublicKey.y.toByteArray().takeLast(32).toByteArray())
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), p256)) as ECPublicKey
    }

    /** Secret ECDH (32 octets, coordonnée x) passé par SHA-256, comme dans UKEY2. */
    fun sharedSecret(mine: KeyPair, peer: ECPublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(mine.private)
        ka.doPhase(peer, true)
        return sha256(ka.generateSecret())
    }

    /** Clés de session, du point de vue de [server] (le destinataire) ou du client (l'expéditeur). */
    class Keys(val encrypt: ByteArray, val decrypt: ByteArray, val sendHmac: ByteArray, val recvHmac: ByteArray, val authKey: ByteArray) {
        val pin: String get() = pin(authKey)
    }

    fun deriveKeys(derivedSecret: ByteArray, clientInit: ByteArray, serverInit: ByteArray, server: Boolean): Keys {
        val info = clientInit + serverInit
        val auth = hkdf(derivedSecret, tr("UKEY2 v1 auth").toByteArray(), info, 32)
        val next = hkdf(derivedSecret, tr("UKEY2 v1 next").toByteArray(), info, 32)
        val d2dClient = hkdf(next, D2D_SALT, "client".toByteArray(), 32)
        val d2dServer = hkdf(next, D2D_SALT, "server".toByteArray(), 32)
        val clientEnc = hkdf(d2dClient, SECURE_MESSAGE_SALT, "ENC:2".toByteArray(), 32)
        val clientSig = hkdf(d2dClient, SECURE_MESSAGE_SALT, "SIG:1".toByteArray(), 32)
        val serverEnc = hkdf(d2dServer, SECURE_MESSAGE_SALT, "ENC:2".toByteArray(), 32)
        val serverSig = hkdf(d2dServer, SECURE_MESSAGE_SALT, "SIG:1".toByteArray(), 32)
        return if (server) Keys(serverEnc, clientEnc, serverSig, clientSig, auth)
        else Keys(clientEnc, serverEnc, clientSig, serverSig, auth)
    }
}

/** Canal chiffré une fois UKEY2 terminé : OfflineFrame ⇄ SecureMessage, numéros de séquence vérifiés. */
class QsSecureChannel(private val keys: QsCrypto.Keys) {
    private var sendSeq = 0
    private var recvSeq = 0

    @Synchronized
    fun seal(frame: OfflineFrame): ByteArray {
        sendSeq++
        val d2d = DeviceToDeviceMessage.newBuilder().setSequenceNumber(sendSeq).setMessage(frame.toByteString()).build().toByteArray()
        val iv = QsCrypto.randomBytes(16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys.encrypt, "AES"), IvParameterSpec(iv))
        val body = cipher.doFinal(d2d)
        val meta = GcmMetadata.newBuilder().setType(GcmType.DEVICE_TO_DEVICE_MESSAGE).setVersion(1).build()
        val hb = HeaderAndBody.newBuilder()
            .setHeader(
                Header.newBuilder().setEncryptionScheme(EncScheme.AES_256_CBC).setSignatureScheme(SigScheme.HMAC_SHA256)
                    .setIv(ByteString.copyFrom(iv)).setPublicMetadata(meta.toByteString()),
            )
            .setBody(ByteString.copyFrom(body))
            .build().toByteArray()
        return SecureMessage.newBuilder()
            .setHeaderAndBody(ByteString.copyFrom(hb))
            .setSignature(ByteString.copyFrom(QsCrypto.hmacSha256(keys.sendHmac, hb)))
            .build().toByteArray()
    }

    fun open(raw: ByteArray): OfflineFrame {
        val sm = SecureMessage.parseFrom(raw)
        val hb = sm.headerAndBody.toByteArray()
        if (!MessageDigest.isEqual(QsCrypto.hmacSha256(keys.recvHmac, hb), sm.signature.toByteArray())) throw IOException(tr("Signature du message invalide"))
        val parsed = HeaderAndBody.parseFrom(hb)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.decrypt, "AES"), IvParameterSpec(parsed.header.iv.toByteArray()))
        val d2d = DeviceToDeviceMessage.parseFrom(cipher.doFinal(parsed.body.toByteArray()))
        recvSeq++
        if (d2d.sequenceNumber != recvSeq) throw IOException(tr("Numéro de séquence inattendu : %1\$s, attendu %2\$s", d2d.sequenceNumber, recvSeq))
        return OfflineFrame.parseFrom(d2d.message)
    }
}
