package app.coverrelay

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.coverrelay.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface Overlay {
    data object Confirm : Overlay
    data class Copying(val done: Int, val total: Int) : Overlay
    data class Message(val title: String, val body: String, val undo: File? = null) : Overlay
    data object Compare : Overlay
    data object History : Overlay
    data class Browse(val frontEnd: FrontEnd, val dir: File?) : Overlay
    data class StartHere(val frontEnd: FrontEnd, val dir: File, val root: File) : Overlay
}

/** How much one copy covers. Starts at one system, so a first try stays small. */
enum class Scope(val label: String) { GAME("One game"), SYSTEM("One system"), ALL("Everything") }

data class UiState(
    val access: Boolean = false,
    /** False until the first-run setup is finished. */
    val ready: Boolean = false,
    val from: FrontEnd = FrontEnd.IISU,
    val to: FrontEnd = FrontEnd.COCOON,
    val roots: Map<FrontEnd, File> = emptyMap(),
    /** Front ends whose folder was chosen by hand. */
    val picked: Set<FrontEnd> = emptySet(),
    /** How many games have art in each front end. Only counted during setup. */
    val counts: Map<FrontEnd, Int> = emptyMap(),
    val kinds: Set<ArtKind> = ArtKind.entries.toSet(),
    val replace: Boolean = false,
    val scanning: Boolean = false,
    val plan: List<GamePlan> = emptyList(),
    val scope: Scope = Scope.SYSTEM,
    val pickedSystem: String? = null,
    val excluded: Set<String> = emptySet(),
    val focused: String? = null,
    val overlay: Overlay? = null,
    val dual: Boolean = false,
    /** Controls on the second screen, artwork on the first. */
    val controlsOnSecond: Boolean = true,
) {
    val systems = plan.groupingBy { it.target.system }.eachCount()
    /** Null means every system, which only [Scope.ALL] allows. */
    val system = pickedSystem?.takeIf { it in systems } ?: if (scope == Scope.ALL) null else systems.keys.firstOrNull()
    val visible = if (system == null) plan else plan.filter { it.target.system == system }
    val game = visible.firstOrNull { it.id == focused } ?: visible.firstOrNull()
    val chosen = if (scope == Scope.GAME) listOfNotNull(game) else visible.filter { it.id !in excluded }
    val items = chosen.flatMap { it.items }
    val availableKinds = ArtKind.entries.filter { it in Layout.of(from).kinds && it in Layout.of(to).kinds }
}

class RelayViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = Storage(app)
    private val prefs = app.getSharedPreferences("relay", Context.MODE_PRIVATE)
    private val copier = Copier(File(Environment.getExternalStorageDirectory(), "CoverRelay/backups"))
    private var scan: Job? = null
    private var copy: Job? = null
    @Volatile private var stopRequested = false

    private val _state = MutableStateFlow(
        UiState(
            ready = prefs.getBoolean("ready", false),
            from = saved("from", FrontEnd.IISU),
            to = saved("to", FrontEnd.COCOON),
            scope = Scope.entries.firstOrNull { it.name == prefs.getString("scope", null) } ?: Scope.SYSTEM,
            controlsOnSecond = prefs.getBoolean("controlsOnSecond", true),
        ),
    )
    val state = _state.asStateFlow()

    private fun saved(key: String, default: FrontEnd) =
        FrontEnd.entries.firstOrNull { it.name == prefs.getString(key, null) } ?: default

    /** Called whenever the app comes to the front, since the other front ends may have changed things. */
    fun refresh() {
        val access = Environment.isExternalStorageManager()
        _state.update { it.copy(access = access) }
        if (access && copy?.isActive != true) rescan()
    }

    private fun rescan() {
        scan?.cancel()
        _state.update { it.copy(scanning = true) }
        scan = viewModelScope.launch {
            val s = _state.value
            val picked = withContext(Dispatchers.IO) { pickedRoots() }
            val roots = withContext(Dispatchers.IO) {
                FrontEnd.entries.mapNotNull { f -> (picked[f] ?: storage.detect(f))?.let { f to it } }.toMap()
            }
            if (!s.ready) {
                _state.update { it.copy(roots = roots, picked = picked.keys, counts = it.counts.filterKeys { f -> it.roots[f] == roots[f] }) }
                roots.forEach { (f, root) ->
                    val n = withContext(Dispatchers.IO) { Layout.of(f).scan(root).games.count { !it.isFolder } }
                    _state.update { it.copy(counts = it.counts + (f to n)) }
                }
                _state.update { it.copy(scanning = false) }
                return@launch
            }
            val plan = withContext(Dispatchers.IO) {
                val from = roots[s.from]
                val to = roots[s.to]
                if (from == null || to == null) emptyList() else {
                    val source = Layout.of(s.from).scan(from)
                    val target = Layout.of(s.to).scan(to)
                    Planner.plan(source, target, RomIndex.scan(storage.romRoots(), source.systems + target.systems), s.kinds, s.replace)
                }
            }
            if (isActive) _state.update {
                it.copy(roots = roots, picked = picked.keys, plan = plan, scanning = false)
            }
        }
    }

    /** A chosen folder may not exist until the first copy, but what it sits in must: the SD card could be out. */
    private fun pickedRoots(): Map<FrontEnd, File> = FrontEnd.entries.mapNotNull { f ->
        prefs.getString("root_$f", null)?.let(::File)?.takeIf { it.exists() || it.parentFile?.exists() == true }?.let { f to it }
    }.toMap()

    fun finishSetup() {
        prefs.edit().putBoolean("ready", true).apply()
        val s = _state.value
        _state.update { it.copy(ready = true) }
        // Start from a pair that's really here, going from the one with the most art.
        val found = s.roots.keys.sortedByDescending { s.counts[it] ?: 0 }
        if (found.size >= 2 && !found.containsAll(listOf(s.from, s.to))) setRoute(found[0], found[1]) else rescan()
    }

    private fun setRoute(from: FrontEnd, to: FrontEnd) {
        prefs.edit().putString("from", from.name).putString("to", to.name).apply()
        _state.update { it.copy(from = from, to = to, plan = emptyList(), excluded = emptySet(), pickedSystem = null) }
        rescan()
    }

    fun setFrom(f: FrontEnd) = _state.value.let { setRoute(f, if (f == it.to) it.from else it.to) }
    fun setTo(f: FrontEnd) = _state.value.let { setRoute(if (f == it.from) it.to else it.from, f) }

    fun toggleKind(kind: ArtKind) {
        _state.update { it.copy(kinds = if (kind in it.kinds) it.kinds - kind else it.kinds + kind) }
        rescan()
    }

    fun setReplace(replace: Boolean) { _state.update { it.copy(replace = replace) }; rescan() }
    fun setSystem(system: String?) = _state.update { it.copy(pickedSystem = system) }
    fun setScope(scope: Scope) {
        prefs.edit().putString("scope", scope.name).apply()
        _state.update { it.copy(scope = scope) }
    }
    fun focus(id: String) = _state.update { it.copy(focused = id) }
    fun toggleGame(id: String) = _state.update {
        if (it.scope == Scope.GAME) it.copy(focused = id) else it.copy(focused = id, excluded = if (id in it.excluded) it.excluded - id else it.excluded + id)
    }

    fun cycleSystem(step: Int) = _state.update {
        val all = (if (it.scope == Scope.ALL) listOf(null) else emptyList()) + it.systems.keys
        if (all.isEmpty()) it else it.copy(pickedSystem = all[Math.floorMod(all.indexOf(it.system) + step, all.size)])
    }

    fun setDual(dual: Boolean) = _state.update { it.copy(dual = dual) }
    fun swapScreens() = _state.update {
        prefs.edit().putBoolean("controlsOnSecond", !it.controlsOnSecond).apply()
        it.copy(controlsOnSecond = !it.controlsOnSecond)
    }

    fun show(overlay: Overlay?) = _state.update { it.copy(overlay = overlay) }
    fun askToCopy() { if (_state.value.run { items.isNotEmpty() && overlay == null && !scanning }) show(Overlay.Confirm) }

    /** Returns false when there was nothing to close. */
    fun back(): Boolean {
        val overlay = _state.value.overlay ?: return false
        if (overlay is Overlay.Copying) return true
        if (overlay is Overlay.Browse && overlay.dir != null) {
            show(overlay.copy(dir = if (overlay.dir in storage.volumes) null else overlay.dir.parentFile))
        } else show(null)
        return true
    }

    fun folders(dir: File?): List<File> =
        if (dir == null) storage.volumes
        else dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }.orEmpty()

    fun pick(frontEnd: FrontEnd, dir: File) {
        when (val pick = Layout.of(frontEnd).check(dir)) {
            is Pick.Found -> useRoot(frontEnd, pick.root)
            is Pick.Empty -> show(Overlay.StartHere(frontEnd, dir, pick.root))
            is Pick.Belongs -> show(Overlay.Message("That's ${pick.frontEnd.label}'s artwork", "${frontEnd.label} arranges its art differently. Choose ${frontEnd.label}'s own folder."))
            Pick.Wrong -> show(Overlay.Message("That isn't ${frontEnd.label}'s artwork", "${dir.name} has no ${frontEnd.label} artwork folders in it. Choose ${frontEnd.label}'s own folder."))
        }
    }

    /** Null goes back to finding it automatically. */
    fun useRoot(frontEnd: FrontEnd, root: File?) {
        prefs.edit().putString("root_$frontEnd", root?.path).apply()
        show(null)
        rescan()
    }

    fun startCopy() {
        val s = _state.value
        val items = s.items
        if (copy?.isActive == true || items.isEmpty()) return
        stopRequested = false
        show(Overlay.Copying(0, items.size))
        copy = viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                val needed = items.sumOf { it.source.length() }
                val free = s.roots.getValue(s.to).let { r -> generateSequence(r) { it.parentFile }.first { it.exists() } }.usableSpace
                if (needed > free - 200_000_000) {
                    return@withContext Overlay.Message("Not enough space", "This copy needs ${size(needed)} and only ${size(free)} is free. Choose fewer systems or images.")
                }
                val result = runCatching {
                    copier.run(items, "${s.from.label} to ${s.to.label}", { stopRequested }) { done ->
                        _state.update { if (it.overlay is Overlay.Copying) it.copy(overlay = Overlay.Copying(done, items.size)) else it }
                    }
                }.getOrElse { return@withContext Overlay.Message("The copy didn't start", it.message ?: "Unknown error") }
                val failed = result.failures.takeIf { it.isNotEmpty() }?.let { f ->
                    "\n\n${f.size} failed. First: ${f[0].file.name}, ${f[0].reason}."
                }.orEmpty()
                Overlay.Message("${images(result.copied)} copied to ${s.to.label}", nextStep(s.to) + failed, result.run)
            }
            show(message)
            rescan()
        }
    }

    fun stopCopy() { stopRequested = true }

    private fun nextStep(to: FrontEnd) = when (to) {
        FrontEnd.COCOON -> "In Cocoon, open Settings, Library & Data, then Rescan Games."
        FrontEnd.IISU -> "Restart iiSU. If art is missing, run its Asset Prep again."
        FrontEnd.ESDE -> "Restart ES-DE to see the new art."
    }

    fun runs(): List<Pair<File, String>> = copier.runs().map { it to "${copier.label(it)}, ${it.name.take(10)} ${it.name.substring(11, 13)}:${it.name.substring(13, 15)}" }

    fun undo(run: File) {
        if (copy?.isActive == true) return
        copy = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { copier.undo(run) } }
            show(result.fold({
                Overlay.Message("Copy undone", "${images(it.undone)} taken back." + if (it.kept > 0) " ${it.kept} had changed since, so they were left alone." else "")
            }, { Overlay.Message("Couldn't undo everything", it.message ?: "Unknown error") }))
            rescan()
        }
    }
}

fun images(n: Int) = if (n == 1) "1 image" else "$n images"
fun size(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${(bytes + 999_999) / 1_000_000} MB"
