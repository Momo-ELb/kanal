package be.elbejjati.filezz.app.data

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Une app installée, telle que le gestionnaire d'apps l'affiche. */
data class InstalledApp(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val apk: File,
    val splits: List<File>,
    val system: Boolean,
    val installedAt: Long,
    val updatedAt: Long,
) {
    /** Taille des fichiers d'installation (APK de base + APK partiels). */
    val apkSize: Long get() = apk.length() + splits.sumOf { it.length() }
}

/** Extraction d'APK : nom du fichier et copie (un seul APK, ou un paquet .apks si l'app est en plusieurs morceaux). */
object ApkExport {
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    fun fileName(label: String, version: String, split: Boolean): String {
        val clean = label.replace(forbidden, "_").trim().trim('.').ifEmpty { "app" }
        val v = version.replace(forbidden, "_").trim()
        return (if (v.isEmpty()) clean else "${clean}_$v") + if (split) ".apks" else ".apk"
    }

    /**
     * Copie l'APK [base] dans [destDir] sous [name]. Avec des [splits], crée un .apks (archive ZIP avec
     * base.apk et les APK partiels), le format que lisent SAI et les installateurs courants.
     */
    fun export(base: File, splits: List<File>, destDir: File, name: String): File {
        destDir.mkdirs()
        val target = FileOps.uniqueTarget(destDir, name)
        if (splits.isEmpty()) {
            base.copyTo(target)
        } else {
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                (listOf(base) + splits).forEachIndexed { i, f ->
                    zip.putNextEntry(ZipEntry(if (i == 0) "base.apk" else f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        return target
    }
}
