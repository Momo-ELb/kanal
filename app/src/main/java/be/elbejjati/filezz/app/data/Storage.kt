package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File

data class Volume(
    val label: String,
    val root: File,
    val total: Long,
    val free: Long,
    val removable: Boolean,
) {
    val used: Long get() = (total - free).coerceAtLeast(0L)
    val usedFraction: Float get() = if (total > 0) used.toFloat() / total else 0f
}

object Storage {

    val internalRoot: File get() = Environment.getExternalStorageDirectory()

    fun volumes(context: Context): List<Volume> {
        val out = ArrayList<Volume>()
        stat(tr("Stockage interne"), internalRoot, false)?.let { out += it }
        val seen = mutableSetOf(internalRoot.absolutePath)
        val sm = context.getSystemService(StorageManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sm?.storageVolumes?.forEach { v ->
                val dir = v.directory ?: return@forEach
                if (v.isPrimary || !seen.add(dir.absolutePath)) return@forEach
                val label = v.getDescription(context) ?: tr("Carte SD")
                stat(label, dir, v.isRemovable)?.let { out += it }
            }
        } else {
            // Android 8 à 10 : on retrouve la racine des volumes à partir des dossiers privés de l'app.
            context.getExternalFilesDirs(null).filterNotNull().forEach { appDir ->
                val path = appDir.absolutePath
                val idx = path.indexOf("/Android/data/")
                if (idx <= 0) return@forEach
                val root = File(path.substring(0, idx))
                if (!seen.add(root.absolutePath)) return@forEach
                val label = sm?.getStorageVolume(root)?.getDescription(context) ?: tr("Carte SD")
                stat(label, root, true)?.let { out += it }
            }
        }
        return out
    }

    private fun stat(label: String, root: File, removable: Boolean): Volume? = runCatching {
        val fs = StatFs(root.absolutePath)
        Volume(label, root, fs.totalBytes, fs.availableBytes, removable)
    }.getOrNull()

    /** Volume qui contient [file] (le plus long préfixe). */
    fun volumeOf(volumes: List<Volume>, file: File): Volume? {
        val p = file.absolutePath
        return volumes.filter { p == it.root.absolutePath || p.startsWith(it.root.absolutePath + "/") }
            .maxByOrNull { it.root.absolutePath.length }
    }

    fun shortLabel(v: Volume): String = if (!v.removable && v.root == internalRoot) tr("Interne") else v.label
}
