package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** Un fichier texte ouvert dans l'éditeur : [text] avec des « \n », plus de quoi le réécrire à l'identique. */
data class TextDoc(val text: String, val charset: Charset, val bom: Boolean, val lineSeparator: String) {
    val encodingLabel: String
        get() = when (charset.name().uppercase(Locale.ROOT)) {
            "UTF-8" -> if (bom) "UTF-8 BOM" else "UTF-8"
            "UTF-16LE", "UTF-16BE" -> "UTF-16"
            "WINDOWS-1252" -> "Windows-1252"
            else -> charset.name()
        } + if (lineSeparator == "\r\n") tr(" · CRLF") else ""
}

class TooLargeForEditorException(val size: Long) : IOException(tr("Fichier trop grand pour l’éditeur"))
class BinaryFileException : IOException(tr("Ce fichier n’est pas du texte"))

object TextDocs {
    /** Au-delà, l'éditeur propose d'ouvrir le fichier dans une autre app. */
    const val MAX_BYTES = 4L * 1024 * 1024

    private val textExtensions = setOf(
        "txt", "md", "markdown", "csv", "tsv", "log", "json", "xml", "html", "htm", "css", "js", "ts", "kt", "kts", "java",
        "py", "sh", "bat", "ps1", "ini", "conf", "cfg", "yaml", "yml", "toml", "properties", "gradle", "sql", "srt", "vtt",
        "env", "gitignore", "nfo", "rtf", "tex", "c", "h", "cpp", "php", "rb", "go", "rs", "swift",
    )

    fun isText(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        val ext = n.substringAfterLast('.', "")
        return ext in textExtensions || n == "readme" || n == "license" || n == "makefile"
    }

    private val windows1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    fun read(file: File): TextDoc {
        val size = file.length()
        if (size > MAX_BYTES) throw TooLargeForEditorException(size)
        return decode(file.readBytes())
    }

    fun decode(bytes: ByteArray): TextDoc {
        val (charset, bom, offset) = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> Triple(Charsets.UTF_8, true, 3)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Triple(Charsets.UTF_16LE, true, 2)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Triple(Charsets.UTF_16BE, true, 2)
            else -> Triple(null, false, 0)
        }
        val body = bytes.copyOfRange(offset, bytes.size)
        val text: String
        val cs: Charset
        if (charset != null) {
            cs = charset
            text = String(body, charset)
        } else {
            if (body.take(8192).any { it == 0.toByte() }) throw BinaryFileException()
            val utf8 = strictUtf8(body)
            if (utf8 != null) { cs = Charsets.UTF_8; text = utf8 } else { cs = windows1252; text = String(body, windows1252) }
        }
        val sep = if (text.contains("\r\n")) "\r\n" else "\n"
        return TextDoc(text.replace("\r\n", "\n"), cs, bom, sep)
    }

    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    fun encode(doc: TextDoc, text: String): ByteArray {
        val body = text.replace("\r\n", "\n").let { if (doc.lineSeparator == "\r\n") it.replace("\n", "\r\n") else it }
            .toByteArray(doc.charset)
        if (!doc.bom) return body
        val bom = when (doc.charset) {
            Charsets.UTF_8 -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            Charsets.UTF_16LE -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            Charsets.UTF_16BE -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            else -> ByteArray(0)
        }
        return bom + body
    }

    /** Enregistre [text] avec l'encodage, le BOM et les fins de ligne d'origine (écriture atomique). */
    fun write(file: File, doc: TextDoc, text: String) {
        val bytes = encode(doc, text)
        val tmp = File(file.parentFile, ".${file.name}.filezz-tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            file.writeBytes(bytes)
            tmp.delete()
        }
    }
}
