package app.coverrelay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.coverrelay.Overlay
import app.coverrelay.RelayViewModel
import app.coverrelay.UiState
import app.coverrelay.core.EmulatorPlan
import app.coverrelay.core.FrontEnd

/** What opens each system in both front ends, with any games that have their own emulator underneath. */
@Composable
fun ColumnScope.Emulators(overlay: Overlay.Emulators, s: UiState, vm: RelayViewModel, first: FocusRequester, list: LazyListState) {
    val plans = overlay.plans
    // Guesses are left for people to look at first.
    val copyable = plans.orEmpty().filter { it.copyable && !it.guess }.toSet()
    Label("Copy emulators", size = 20, bold = true)
    when {
        plans == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primary, Raised)
        plans.isEmpty() -> Label("${s.from.label} and ${s.to.label} have no systems in common yet.", color = Muted, lines = 3)
        else -> {
            if (overlay.made.isNotEmpty()) Label("Last backups: ${overlay.made}\nChanged an emulator since? Back up again first.", color = Muted, size = 12, lines = 3)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                Row(Modifier.weight(2f).padding(start = 40.dp, end = 10.dp), Arrangement.spacedBy(10.dp)) {
                    Label("System", Modifier.weight(1f), Muted, bold = true)
                    Label(s.from.label, Modifier.weight(1f), s.from.color, bold = true)
                }
                Label(s.to.label, Modifier.weight(1f).padding(start = 10.dp), s.to.color, bold = true)
            }
            LazyColumn(Modifier.weight(1f, fill = false), list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(plans, key = { "${it.system}/${it.file}" }) { plan ->
                    EmulatorRow(plan, plan in overlay.picks, plan.source in overlay.changed, s, { vm.chooseEmulator(overlay, plan) }) { vm.pickEmulators(if (plan in overlay.picks) overlay.picks - plan else overlay.picks + plan) }
                }
            }
            if (s.to == FrontEnd.ESDE && overlay.picks.isNotEmpty()) Warning("Close ES-DE before copying, or it may change them back.")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (overlay.picks.isNotEmpty()) Action("Copy ${overlay.picks.size}") { vm.copyEmulators() }
        if (copyable.isNotEmpty()) {
            val all = overlay.picks.containsAll(copyable)
            Action(if (all) "Select none" else "Select all", primary = false) { vm.pickEmulators(if (all) emptySet() else overlay.picks + copyable) }
        }
        Action("Close", Modifier.focusRequester(first), primary = false) { vm.back() }
    }
}

@Composable
private fun EmulatorRow(plan: EmulatorPlan, on: Boolean, changed: Boolean, s: UiState, onChoose: () -> Unit, onClick: () -> Unit) {
    val color = s.to.color
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.weight(2f).fillMaxHeight().press(enabled = plan.copyable, role = Role.Checkbox, onClick = onClick).background(Raised).alpha(if (plan.copyable) 1f else 0.5f).padding(10.dp, 8.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            if (!plan.copyable) Spacer(Modifier.size(20.dp))
            else Box(Modifier.size(20.dp).clip(Soft).background(if (on) color else Ground).border(1.dp, if (on) color else Muted, Soft), Alignment.Center) {
                if (on) Label("✓", color = Ground, size = 12, bold = true)
            }
            Label(plan.file?.substringBeforeLast('.') ?: plan.system, Modifier.weight(1f).padding(start = if (plan.file == null) 0.dp else 8.dp), bold = plan.file == null, lines = 2)
            Column(Modifier.weight(1f)) {
                Label(plan.from.label, lines = 2)
                if (changed && plan.copyable) Label("Changed", color = s.from.color, size = 12, bold = true)
            }
        }
        // What it uses now, or what it's about to. Either way it can be changed.
        Row(Modifier.weight(1f).fillMaxHeight().press(onClick = onChoose).background(Raised).padding(10.dp, 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            val unsupported = plan.to == null && plan.now == null
            Label(
                when {
                    on -> plan.to!!.emulator.label
                    unsupported -> "Choose"
                    plan.guess -> "Try ${plan.to!!.emulator.label}"
                    else -> plan.now?.label ?: if (plan.file == null) "Not set" else "Same as system"
                },
                Modifier.weight(1f), if (on || unsupported || plan.guess) color else Muted, bold = on || unsupported, lines = 2,
            )
            Label("▾", color = Muted)
        }
    }
}

/** Every emulator the other front end has for this system. */
@Composable
fun ColumnScope.ChooseEmulator(overlay: Overlay.ChooseEmulator, s: UiState, vm: RelayViewModel, first: FocusRequester) {
    val plan = overlay.plan
    Label("${s.to.label} emulator for ${plan.file?.substringBeforeLast('.') ?: plan.system}", size = 20, bold = true, lines = 2)
    Label(if (overlay.options.isEmpty()) "CoverRelay doesn't know any for this system." else "${s.from.label} uses ${plan.from.label}. CoverRelay remembers what you choose.", color = Muted, lines = 2)
    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(overlay.options, key = { it.first.id }) { (known, here) ->
            val current = known == plan.to
            Row(
                Modifier.fillMaxWidth().press { vm.useEmulator(overlay, known) }.background(if (current) s.to.color else Raised).padding(14.dp, 10.dp), Arrangement.spacedBy(10.dp),
            ) {
                Label(known.emulator.label, Modifier.weight(1f), if (current) Ground else Ink, bold = true)
                val note = if (!here) "Not installed" else when (known.emulator.packages.singleOrNull().takeIf { known.emulator.core != null }) {
                    "com.retroarch.aarch64" -> "RetroArch 64-bit"
                    "com.retroarch.ra32" -> "RetroArch 32-bit"
                    "com.retroarch" -> "RetroArch"
                    else -> ""
                }
                Label(note, color = if (current) Ground else Muted)
            }
        }
    }
    Action("Back", Modifier.focusRequester(first), primary = false) { vm.back() }
}
