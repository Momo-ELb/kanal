package be.elbejjati.filezz.app.util

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import be.elbejjati.filezz.app.data.Kinds
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Fmt {
    /** 2516582 → « 2,4 Mo » (« 2.4 MB » en anglais) : unités et séparateur décimal de la langue de l'app. */
    fun size(bytes: Long): String {
        val units = arrayOf(tr("o"), tr("Ko"), tr("Mo"), tr("Go"), tr("To"))
        if (bytes < 1024) return "$bytes ${units[0]}"
        var v = bytes.toDouble()
        var i = 0
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024
            i++
        }
        val loc = I18n.locale
        val s = if (v >= 100) String.format(loc, "%.0f", v)
        else String.format(loc, "%.1f", v).let { t -> if (t.endsWith("0") && t.length >= 2 && !t[t.length - 2].isDigit()) t.dropLast(2) else t }
        return "$s ${units[i]}"
    }

    fun count(n: Int): String = trn(n, tr("%1\$s élément", n), tr("%1\$s éléments", n))

    fun files(n: Int): String = trn(n, tr("%1\$s fichier", n), tr("%1\$s fichiers", n))

    /** « aujourd’hui », « hier », « 15 déc. » ou « 15 déc. 2025 ». */
    fun date(ms: Long): String {
        if (ms <= 0) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = ms }
        val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
        val dayDiff = now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> tr("aujourd’hui")
            sameYear && dayDiff == 1 -> tr("hier")
            sameYear -> SimpleDateFormat(tr("d MMM"), I18n.locale).format(Date(ms))
            else -> SimpleDateFormat(tr("d MMM yyyy"), I18n.locale).format(Date(ms))
        }
    }

    /** « 17 décembre 2026 à 19:30 » (format de la langue de l'app). */
    fun dateTime(ms: Long): String =
        if (I18n.lang == "fr") SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRENCH).format(Date(ms))
        else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.LONG, java.text.DateFormat.SHORT, I18n.locale).format(Date(ms))

    /** « à l’instant », « il y a 3 min », « il y a 2 h ». */
    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        val s = ((now - ms) / 1000).coerceAtLeast(0)
        return when {
            s < 45 -> tr("à l’instant")
            s < 3600 -> tr("il y a %1\$s min", (s + 30) / 60)
            s < 86400 -> tr("il y a %1\$s h", s / 3600)
            else -> tr("il y a %1\$s j", s / 86400)
        }
    }

    fun since(ms: Long, now: Long = System.currentTimeMillis()): String {
        val s = ((now - ms) / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> tr("depuis quelques secondes")
            s < 3600 -> tr("depuis %1\$s min", s / 60)
            else -> tr("depuis %1\$s h %2\$s min", s / 3600, (s % 3600) / 60)
        }
    }
}

object Intents {
    private fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun open(context: Context, file: File, chooser: Boolean = false) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri(context, file), Kinds.mime(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val toStart = if (chooser) Intent.createChooser(intent, tr("Ouvrir avec")) else intent
        try {
            context.startActivity(toStart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            if (!chooser) {
                // Type inconnu : proposer toutes les apps.
                val any = Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, file), "*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    context.startActivity(Intent.createChooser(any, tr("Ouvrir avec")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    toast(context, tr("Aucune app ne peut ouvrir ce fichier"))
                }
            } else {
                toast(context, tr("Aucune app ne peut ouvrir ce fichier"))
            }
        } catch (e: IllegalArgumentException) {
            toast(context, tr("Ce fichier ne peut pas être partagé avec une autre app"))
        }
    }

    fun share(context: Context, files: List<File>) {
        val only = files.filter { it.isFile }
        if (only.isEmpty()) {
            toast(context, tr("Seuls les fichiers peuvent être partagés"))
            return
        }
        try {
            val uris = ArrayList(only.map { uri(context, it) })
            val mimes = only.map { Kinds.mime(it) }.distinct()
            val type = when {
                mimes.size == 1 -> mimes[0]
                mimes.all { it.substringBefore('/') == mimes[0].substringBefore('/') } -> mimes[0].substringBefore('/') + "/*"
                else -> "*/*"
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            intent.type = type
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, tr("Partager")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast(context, tr("Partage impossible : %1\$s", e.message))
        }
    }

    fun shareText(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { context.startActivity(Intent.createChooser(intent, tr("Partager")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { toast(context, tr("Partage impossible")) }
    }

    /** Toast affiché sur le fil principal, d'où qu'on l'appelle (coroutines, threads d'E/S). */
    fun toast(context: Context, text: String, long: Boolean = false) {
        val app = context.applicationContext
        val show = { Toast.makeText(app, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) show()
        else android.os.Handler(android.os.Looper.getMainLooper()).post(show)
    }
}

/** Type d'appareil : TV (D-pad, pas d'écran tactile). */
object Device {
    fun isTv(context: Context): Boolean {
        val ui = context.getSystemService(android.app.UiModeManager::class.java)
        return ui?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
}

object Perms {
    fun hasAllFiles(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /**
     * Android 11+ : ouvre l'écran « Accès à tous les fichiers » pour Filezz.
     * Renvoie false si aucun écran ne l'accorde (cas de nombreuses TV Android : il faut passer par adb).
     */
    fun openAllFilesSettings(activity: Activity): Boolean {
        val pkg = Uri.parse("package:${activity.packageName}")
        val pm = activity.packageManager
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
        for (i in candidates) {
            if (i.resolveActivity(pm) == null) continue
            if (runCatching { activity.startActivity(i) }.isSuccess) return true
        }
        runCatching { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        return false
    }

    /** Commande à taper depuis un PC quand la TV n'a pas d'écran pour l'accès à tous les fichiers. */
    fun adbGrantCommand(context: Context) = "adb shell appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow"

    val legacyStoragePermissions = arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
    )
}
