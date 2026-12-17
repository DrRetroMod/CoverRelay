package app.coverrelay

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import app.coverrelay.core.Release
import app.coverrelay.core.Releases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Keeps CoverRelay up to date from its GitHub releases. This is the only part that uses the internet.
 *
 * When the app opens, at most twice a day, it looks for a newer release and downloads it. It checks that the APK is
 * CoverRelay, newer, and signed with the same key. Nothing is installed until the user chooses to, as that closes the app.
 */
@SuppressLint("StaticFieldLeak") // The application's context.
object Updates {
    sealed interface Phase {
        data object Idle : Phase
        data object Checking : Phase
        data object UpToDate : Phase
        data class Downloading(val version: String) : Phase
        /** Downloaded and checked, waiting for the user. */
        data class Ready(val version: String) : Phase
        data class Installing(val version: String) : Phase
        data class Failed(val reason: String) : Phase
    }

    data class State(val phase: Phase = Phase.Idle, val automatic: Boolean = true)

    private const val FEED = "https://api.github.com/repos/DrRetroMod/CoverRelay/releases?per_page=20"
    private const val EVERY = 12 * 3600_000L
    /** A restart is only for an install that has just finished. */
    private const val RECENT = 10 * 60_000L

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val file get() = File(app.cacheDir, "update.apk")
    /** The install handed to Android, or -1. */
    @Volatile private var session = -1

    private val current: PackageInfo get() = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    val version: String get() = current.versionName.orEmpty()

    /** Called whenever the app comes to the front. */
    fun opened(context: Context) {
        app = context.applicationContext
        _state.update { it.copy(automatic = prefs.getBoolean("automatic", true)) }
        val since = System.currentTimeMillis() - prefs.getLong("checked", 0)
        if (!_state.value.automatic || _state.value.phase.let { it !is Phase.Idle && it !is Phase.Failed && it !is Phase.UpToDate }) return
        // One downloaded earlier is still waiting, and may not be the newest by now.
        if (since !in 0..EVERY || file.exists()) look(quietly = true, online = since !in 0..EVERY)
    }

    fun setAutomatic(on: Boolean) {
        prefs.edit().putBoolean("automatic", on).apply()
        _state.update { it.copy(automatic = on) }
    }

    fun checkNow() = look(quietly = false, online = true)

    private fun set(phase: Phase) = _state.update { it.copy(phase = phase) }

    private fun look(quietly: Boolean, online: Boolean) {
        val before = _state.value
        if (before.phase is Phase.Checking || before.phase is Phase.Downloading || before.phase is Phase.Installing) return
        if (!_state.compareAndSet(before, before.copy(phase = Phase.Checking))) return
        scope.launch {
            try {
                val waiting = file.takeIf { it.exists() && problem(it) == null }?.let { archive(it)?.versionName }
                if (waiting == null) file.delete()
                val release = if (online) Releases.newest(read(FEED) { it.bufferedReader().readText() }, waiting ?: version) else null
                if (online) prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
                set(
                    when {
                        release != null -> download(release)
                        waiting != null -> Phase.Ready(waiting)
                        else -> if (quietly) Phase.Idle else Phase.UpToDate
                    },
                )
            } catch (e: Exception) {
                Log.w("CoverRelay", "update", e)
                set(if (quietly) Phase.Idle else Phase.Failed("Couldn't reach GitHub. Try again"))
            }
            if (quietly && _state.value.phase is Phase.Failed) set(Phase.Idle)
        }
    }

    private fun download(release: Release): Phase {
        set(Phase.Downloading(release.version))
        // Under another name until it's whole, so one cut short is never taken for an update.
        val part = File(app.cacheDir, "update.part")
        read(release.apk) { input -> part.outputStream().use { input.copyTo(it) } }
        problem(part)?.let { part.delete(); return Phase.Failed(it) }
        file.delete()
        check(part.renameTo(file))
        return Phase.Ready(release.version)
    }

    private fun <T> read(url: String, body: (InputStream) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "CoverRelay")
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.use(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun archive(file: File) = app.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)

    /** Why this APK can't be installed over this copy, or null if it can. Android checks the signature again. */
    private fun problem(file: File): String? {
        fun PackageInfo.signers() = signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        val (new, old) = (archive(file) ?: return "The download was damaged. Try again") to current
        return when {
            new.packageName != old.packageName || new.longVersionCode <= old.longVersionCode -> "The download wasn't a newer CoverRelay"
            new.signers() != old.signers() -> "The update has a different signature"
            else -> null
        }
    }

    /** Hands the downloaded update to Android, which closes the app to install it. */
    fun install() {
        val ready = _state.value.phase as? Phase.Ready ?: return
        set(Phase.Installing(ready.version))
        scope.launch {
            try {
                val installer = app.packageManager.packageInstaller
                installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                // Once CoverRelay has installed itself, Android can skip asking.
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = installer.createSession(params)
                session = id
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val answer = Intent(app, UpdateReceiver::class.java)
                    val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    // Written now: the app is gone by the time it's needed.
                    prefs.edit().putLong("restart", System.currentTimeMillis()).commit()
                    s.commit(PendingIntent.getBroadcast(app, id, answer, mutable or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
                }
            } catch (e: Exception) {
                Log.w("CoverRelay", "install", e)
                finished("The update couldn't be installed", session)
            }
        }
    }

    /** Gives up on an install Android hasn't finished. It stays ready for another try. */
    fun cancel() {
        val installing = _state.value.phase as? Phase.Installing ?: return
        val id = session
        session = -1
        if (id >= 0) runCatching { app.packageManager.packageInstaller.abandonSession(id) }
        prefs.edit().remove("restart").apply()
        set(Phase.Ready(installing.version))
    }

    internal fun answered(context: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        // Not about this install, or the app was closed meanwhile.
        if (id != session || session < 0) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                // From the main screen, so it opens there.
                MainActivity.now?.startActivity(ask) ?: context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> cancel()
            else -> {
                Log.w("CoverRelay", "install: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                finished("The update couldn't be installed", id)
            }
        }
    }

    private fun finished(failure: String, id: Int) {
        if (id != session) return
        session = -1
        file.delete()
        prefs.edit().remove("restart").apply()
        set(Phase.Failed(failure))
    }

    /** In the new version, as soon as it's installed. */
    internal fun replaced(context: Context) {
        app = context.applicationContext
        val asked = prefs.getLong("restart", 0)
        prefs.edit().remove("restart").apply()
        file.delete()
        if (System.currentTimeMillis() - asked !in 0..RECENT) return
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { runCatching { context.startActivity(it) } }
    }
}

/** Hears from Android how an install is going, and in the new version, that it has replaced the old one. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) =
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updates.replaced(context) else Updates.answered(context, intent)
}
