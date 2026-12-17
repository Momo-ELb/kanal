package be.elbejjati.filezz.app.backup

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import android.os.Environment
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import be.elbejjati.filezz.app.data.BackupConfig
import be.elbejjati.filezz.app.data.BackupIndex
import be.elbejjati.filezz.app.data.BackupOutcome
import be.elbejjati.filezz.app.data.BackupProgress
import be.elbejjati.filezz.app.data.BackupRun
import be.elbejjati.filezz.app.data.BackupRunner
import be.elbejjati.filezz.app.data.BackupSource
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Reach
import be.elbejjati.filezz.app.data.RemoteFs
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.WebDavFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Sauvegarde automatique côté Android : une tâche WorkManager toutes les 15 minutes (Wi-Fi, batterie correcte,
 * en charge si demandé) qui regarde si la destination répond et, si oui, envoie les nouveaux fichiers.
 * « Sauvegarder maintenant » lance la même passe tout de suite.
 */
object Backups {
    private const val WORK_PERIODIC = "filezz-backup"
    private const val WORK_NOW = "filezz-backup-now"
    private val mutex = Mutex()

    data class State(val active: Boolean = false, val progress: BackupProgress? = null, val last: BackupRun? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun index(context: Context) = BackupIndex(File(context.filesDir, "backup"))

    /** Au démarrage de l'app : dernière passe connue, planification à jour. */
    fun init(context: Context) {
        runCatching {
            _state.update { it.copy(last = index(context).history().firstOrNull()) }
            schedule(context)
        }
    }

    fun save(context: Context, cfg: BackupConfig) {
        Prefs(context).backup = cfg
        schedule(context)
    }

    fun schedule(context: Context) {
        val cfg = Prefs(context).backup
        val wm = WorkManager.getInstance(context)
        if (!cfg.enabled || !cfg.configured) {
            wm.cancelUniqueWork(WORK_PERIODIC)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (cfg.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(cfg.chargingOnly)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = PeriodicWorkRequestBuilder<BackupWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build()
        wm.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** « Sauvegarder maintenant » : tout de suite, sans attendre le Wi-Fi ni la charge (la destination doit répondre). */
    fun runNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<BackupWorker>().setInputData(workDataOf(KEY_MANUAL to true)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, req)
        _state.update { it.copy(active = true) }
    }

    /** Une passe complète (appelée par la tâche). Null si la sauvegarde n'est pas configurée. */
    suspend fun runOnce(context: Context, manual: Boolean): BackupRun? = withContext(Dispatchers.IO) {
        val prefs = Prefs(context)
        val cfg = prefs.backup
        if (!cfg.configured || (!manual && !cfg.enabled)) {
            _state.update { it.copy(active = false) }
            return@withContext null
        }
        mutex.withLock {
            val index = index(context)
            val target = open(prefs, cfg.connId)
            if (target == null) {
                val r = BackupRun(System.currentTimeMillis(), BackupOutcome.ERROR, message = tr("La connexion choisie n’existe plus"))
                index.addRun(r)
                _state.update { it.copy(active = false, progress = null, last = r) }
                return@withLock r
            }
            val (fs, host, port, owned) = target
            _state.update { it.copy(active = true, progress = null) }
            try {
                val runner = BackupRunner(fs, destKey(cfg), cfg.remoteDir, sources(context, cfg), index, reachable = { Reach.tcp(host, port) })
                val r = runner.run { p -> _state.update { it.copy(progress = p) } }
                _state.update { it.copy(last = r) }
                r
            } finally {
                if (owned) runCatching { fs.close() }
                _state.update { it.copy(active = false, progress = null, last = index.history().firstOrNull() ?: it.last) }
            }
        }
    }

    fun destKey(cfg: BackupConfig) = "${cfg.connId}:${cfg.remoteDir}"

    private data class Target(val fs: RemoteFs, val host: String, val port: Int, val owned: Boolean)

    /** Système de fichiers de la destination : une instance à part (pas celle de l'explorateur) sauf pour SMB. */
    private fun open(prefs: Prefs, id: String): Target? {
        prefs.smbServers.firstOrNull { it.id == id }?.let { s -> return Target(Remotes.of(s), s.host.substringBefore(':'), 445, false) }
        val c = prefs.remotes.firstOrNull { it.id == id } ?: return null
        val (host, port) = if (c.type == ConnType.WEBDAV) {
            val u = runCatching { WebDavFs.baseUrl(c) }.getOrNull()
            (u?.host ?: c.host) to (u?.port ?: c.port)
        } else {
            c.host.substringBefore('/') to c.port
        }
        return Target(Remotes.create(c), host, port, true)
    }

    /** Sous-dossier distant d'un dossier sauvegardé : son chemin depuis la racine du stockage (« DCIM/Camera »). */
    fun remoteSub(context: Context, dir: File): String {
        val root = Storage.internalRoot
        if (dir.absolutePath.startsWith(root.absolutePath + "/")) return dir.relativeTo(root).invariantSeparatorsPath
        val vol = runCatching { Storage.volumeOf(Storage.volumes(context), dir) }.getOrNull()
        return if (vol != null) listOf(vol.label, dir.relativeTo(vol.root).invariantSeparatorsPath).filter { it.isNotEmpty() }.joinToString("/")
        else dir.name
    }

    fun sources(context: Context, cfg: BackupConfig): List<BackupSource> =
        cfg.sources.map { File(it) }.map { BackupSource(it, remoteSub(context, it)) }

    /** Dossiers proposés : appareil photo, captures, WhatsApp… (ceux qui existent), plus ceux déjà choisis. */
    fun suggestions(cfg: BackupConfig): List<File> {
        val root = Storage.internalRoot
        val defaults = listOf(
            "${Environment.DIRECTORY_DCIM}/Camera", "${Environment.DIRECTORY_PICTURES}/Screenshots", "${Environment.DIRECTORY_DCIM}/Screenshots",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video",
            Environment.DIRECTORY_DOCUMENTS,
        ).map { File(root, it) }.filter { it.isDirectory }
        return (defaults + cfg.sources.map { File(it) }).distinctBy { it.absolutePath }
    }

    fun label(dir: File): String = when {
        dir.name == "Camera" && dir.parentFile?.name == Environment.DIRECTORY_DCIM -> tr("Appareil photo")
        dir.name == "Screenshots" -> tr("Captures d’écran")
        else -> dir.name
    }

    /** Résumé pour l'accueil. */
    fun summary(context: Context): String {
        val cfg = Prefs(context).backup
        val st = state.value
        return when {
            !cfg.configured -> tr("Photos vers ton NAS ou PC")
            st.active -> tr("En cours…")
            !cfg.enabled -> tr("Désactivée")
            else -> when (st.last?.outcome) {
                null -> tr("En attente")
                BackupOutcome.OK -> (st.last?.left ?: 0).let { n -> if (n == 0) tr("À jour") else tr("%1\$s à envoyer", n) }
                BackupOutcome.UNREACHABLE -> tr("Attend la destination")
                BackupOutcome.ERROR -> tr("Erreur")
                BackupOutcome.CANCELLED -> tr("Interrompue")
            }
        }
    }

    const val KEY_MANUAL = "manual"
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        Backups.runOnce(applicationContext, inputData.getBoolean(Backups.KEY_MANUAL, false))
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.success()
    }
}
