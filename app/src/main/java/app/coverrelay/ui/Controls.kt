package app.coverrelay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.coverrelay.*
import app.coverrelay.core.ArtKind
import app.coverrelay.core.FrontEnd
import app.coverrelay.core.GamePlan

@Composable
fun Controls(s: UiState, vm: RelayViewModel, openAccessSetting: () -> Unit) {
    if (!s.access) { Access(s.dual, openAccessSetting); return }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        CompositionLocalProvider(LocalReachable provides (s.overlay == null)) { if (!s.ready) Folders(s, vm) else Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f)) {
                if (maxWidth >= 700.dp) {
                    Row(Modifier.fillMaxSize().padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
                            Route(s, vm)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ShowChoice(s, vm) }
                            Options(s, vm)
                        }
                        Games(s, vm, Modifier.weight(1f))
                    }
                } else {
                    var options by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(10.dp)) {
                        Route(s, vm)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShowChoice(s, vm, !options) { options = false }
                            Choice("Options", options, Modifier.weight(1f)) { options = !options }
                        }
                        if (options) Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) { Options(s, vm) }
                        else Games(s, vm, Modifier.weight(1f))
                    }
                }
            }
            Legend(
                listOf(
                    Triple("X", if (s.dual) "Swap screens" else "Compare", { secondary(vm) }.takeIf { s.dual || s.game != null }),
                    Triple("Y", if (s.items.isEmpty()) "Copy" else "Copy ${images(s.items.size)}", vm::askToCopy.takeIf { s.items.isNotEmpty() && !s.scanning }),
                ),
            )
        } }
        s.overlay?.let { Overlays(it, s, vm) }
    }
}

@Composable
private fun Route(s: UiState, vm: RelayViewModel) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        RouteRow("From", s.from, vm::setFrom)
        RouteRow("To", s.to, vm::setTo)
    }
}

@Composable
private fun RouteRow(label: String, selected: FrontEnd, onPick: (FrontEnd) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Label(label, Modifier.width(42.dp), Muted)
        FrontEnd.entries.forEach { Choice(it.label, it == selected, Modifier.weight(1f), it.color) { onPick(it) } }
    }
}

/** Which games to list. [active] is false while the list is hidden. */
@Composable
private fun RowScope.ShowChoice(s: UiState, vm: RelayViewModel, active: Boolean = true, onPick: () -> Unit = {}) {
    Choice("All games", active && s.showAll, Modifier.weight(1f)) { vm.setShowAll(true); onPick() }
    Choice("To copy", active && !s.showAll, Modifier.weight(1f)) { vm.setShowAll(false); onPick() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(s: UiState, vm: RelayViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("How much", color = Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Scope.entries.forEach { Choice(it.label, it == s.scope) { vm.setScope(it) } }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Existing art", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("Keep it", !s.replace, Modifier.weight(1f)) { vm.setReplace(false) }
            Choice("Replace it", s.replace, Modifier.weight(1f)) { vm.setReplace(true) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Copy these", color = Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.availableKinds.forEach { Choice(it.label, it in s.kinds) { vm.toggleKind(it) } }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("Folders", color = Muted)
        listOf(s.from, s.to).forEach { f ->
            Row(Modifier.fillMaxWidth().press { vm.show(Overlay.Browse(f, null)) }.background(Panel).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                Label(f.label, Modifier.width(56.dp), f.color, bold = true)
                Label(s.roots[f]?.path?.removePrefix("/storage/emulated/0/") ?: "Not found. Choose it", Modifier.weight(1f), Muted, 12, lines = 2)
            }
        }
        Choice("Undo a past copy", false, Modifier.fillMaxWidth()) { vm.show(Overlay.History) }
    }
}

@Composable
private fun Games(s: UiState, vm: RelayViewModel, modifier: Modifier) {
    Column(modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
        val missing = listOf(s.from, s.to).firstOrNull { it !in s.roots }
        when {
            s.scanning && s.games.isEmpty() -> Reading(s)
            missing != null -> Empty("${missing.label} wasn't found", "Choose its folder under Folders.")
            s.plan.isEmpty() -> Empty(
                "Nothing to copy",
                if (s.games.isEmpty()) "There's no art in ${s.from.label} or ${s.to.label} yet." else if (s.replace) "${s.to.label} already has the same art." else "${s.to.label} has no gaps ${s.from.label} can fill. To overwrite its art, choose Replace it.",
            )
            else -> {
                val systems = rememberLazyListState()
                LaunchedEffect(s.system) { systems.animateScrollToItem(maxOf(0, s.systems.keys.indexOf(s.system))) }
                LazyRow(state = systems, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (s.scope == Scope.ALL) item { Choice("All ${s.plan.size}", s.system == null) { vm.setSystem(null) } }
                    items(s.systems.entries.toList(), key = { it.key }) { (name, n) -> Choice("$name $n", s.system == name) { vm.setSystem(name) } }
                }
                if (s.scanning) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Label(if (s.reading) "Checking for changes" else "Matching games", color = Muted, size = 12)
                    LinearProgressIndicator({ s.progress }, Modifier.weight(1f), MaterialTheme.colorScheme.primary, Raised)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(s.visible, key = { it.id }) { GameRow(it, it in s.chosen, it.id == s.game?.id, s, vm) }
                }
            }
        }
    }
}

@Composable
private fun Empty(title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Label(title, size = 20, bold = true, lines = 2)
        Label(body, color = Muted, lines = 4)
    }
}

@Composable
private fun GameRow(game: GamePlan, included: Boolean, shown: Boolean, s: UiState, vm: RelayViewModel) {
    val copies = game.items.isNotEmpty()
    Row(
        Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) vm.focus(game.id) }
            // A first tap shows the game's art. The gamepad has already done that by moving here, so A ticks it.
            .press(role = Role.Checkbox) { if (shown) vm.toggleGame(game.id) else vm.focus(game.id) }
            .background(if (shown) Raised else Panel).padding(8.dp).alpha(if (included || !copies) 1f else 0.45f),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Slot("icon", game.source.file(ArtKind.ICON) ?: game.existing?.file(ArtKind.ICON), Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Label(game.target.name, bold = true)
            Label(describe(game, s), color = Muted, size = 12)
        }
        if (copies) Box(
            Modifier.size(48.dp).clearAndSetSemantics { }.focusProperties { canFocus = false }
                .clickable(enabled = LocalReachable.current) { vm.toggleGame(game.id) },
            Alignment.Center,
        ) {
            Box(Modifier.size(24.dp).clip(Soft).background(if (included) s.to.color else Ground), Alignment.Center) {
                if (included) Label("✓", color = Ground, bold = true)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Overlays(overlay: Overlay, s: UiState, vm: RelayViewModel) {
    if (overlay is Overlay.Compare) {
        Box(Modifier.fillMaxSize().background(Ground).clickable { vm.back() }) { Showcase(s) }
        return
    }
    val first = firstFocus(overlay::class)
    Box(Modifier.fillMaxSize().background(Color(0xE612171A)).clickable(enabled = false) {}.padding(16.dp), Alignment.Center) {
        // Keeps the D-pad inside the dialog.
        Column(Modifier.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().widthIn(max = 520.dp).clip(Soft).background(Panel).padding(20.dp), Arrangement.spacedBy(14.dp)) {
            when (overlay) {
                Overlay.Confirm -> {
                    val replacing = s.items.count { it.replaces.isNotEmpty() }
                    Label("Copy ${images(s.items.size)} to ${s.to.label}?", size = 20, bold = true, lines = 2)
                    Label(
                        (if (s.chosen.size == 1) "For ${s.chosen[0].target.name}. " else "For ${s.chosen.size} games in ${s.system ?: "${s.systems.size} systems"}. ") + if (replacing == 0) "Nothing already in ${s.to.label} will change."
                        else "$replacing will replace art ${s.to.label} already has. The old files are backed up, so you can undo this.",
                        color = Muted, lines = 5,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Copy", Modifier.focusRequester(first)) { vm.startCopy() }
                        Action("Cancel", primary = false) { vm.back() }
                    }
                }
                is Overlay.Copying -> {
                    Label("Copying to ${s.to.label}", size = 20, bold = true)
                    LinearProgressIndicator({ overlay.done / overlay.total.toFloat() }, Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primary, Raised)
                    Label("${overlay.done} of ${overlay.total}", color = Muted)
                    Action("Stop", Modifier.focusRequester(first), primary = false) { vm.stopCopy() }
                }
                is Overlay.Message -> {
                    Label(overlay.title, size = 20, bold = true, lines = 3)
                    Label(overlay.body, color = Muted, lines = 8)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Done", Modifier.focusRequester(first)) { vm.back() }
                        overlay.undo?.let { Action("Undo", primary = false) { vm.undo(it) } }
                    }
                }
                Overlay.History -> {
                    val runs = remember { vm.runs() }
                    Label("Undo a past copy", size = 20, bold = true)
                    if (runs.isEmpty()) Label("You haven't copied anything yet.", color = Muted)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(runs) { (run, label) ->
                            Row(Modifier.fillMaxWidth().press { vm.undo(run) }.background(Raised).padding(14.dp)) { Label(label) }
                        }
                    }
                    Action("Close", Modifier.focusRequester(first), primary = false) { vm.back() }
                }
                is Overlay.Browse -> {
                    val folders = remember(overlay.dir) { vm.folders(overlay.dir) }
                    Label("Choose ${overlay.frontEnd.label}'s folder", size = 20, bold = true)
                    Label(overlay.dir?.path ?: "Storage", color = Muted, lines = 2)
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(folders, key = { it.path }) { f ->
                            Row(Modifier.fillMaxWidth().press { vm.show(overlay.copy(dir = f)) }.background(Raised).padding(12.dp)) {
                                Label(if (overlay.dir == null && f.path == "/storage/emulated/0") "Internal storage" else f.name)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (overlay.dir == null && overlay.frontEnd in s.picked) Action("Find it for me") { vm.useRoot(overlay.frontEnd, null) }
                        overlay.dir?.let { Action("Use this folder") { vm.pick(overlay.frontEnd, it) } }
                        Action("Back", Modifier.focusRequester(first), primary = false) { vm.back() }
                    }
                }
                is Overlay.StartHere -> {
                    Label("No ${overlay.frontEnd.label} art here yet", size = 20, bold = true, lines = 2)
                    Label("If ${overlay.dir.name} is the folder ${overlay.frontEnd.label} uses, CoverRelay can put its art here.", color = Muted, lines = 4)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Action("Use it") { vm.useRoot(overlay.frontEnd, overlay.root) }
                        Action("Choose another", Modifier.focusRequester(first), primary = false) { vm.show(Overlay.Browse(overlay.frontEnd, overlay.dir)) }
                    }
                }
                Overlay.Compare -> Unit
            }
        }
    }
}
