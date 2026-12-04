package app.coverrelay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
fun ColumnScope.Emulators(overlay: Overlay.Emulators, s: UiState, vm: RelayViewModel, first: FocusRequester) {
    val plans = overlay.plans
    val copyable = plans.orEmpty().filter { it.copyable }.toSet()
    Label("Copy emulators", size = 20, bold = true)
    when {
        plans == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primary, Raised)
        plans.isEmpty() -> Label("${s.from.label} and ${s.to.label} have no systems in common yet.", color = Muted, lines = 3)
        else -> {
            if (overlay.made.isNotEmpty()) Label("Last backups: ${overlay.made}\nChanged an emulator since? Back up again first.", color = Muted, size = 12, lines = 3)
            Columns(Modifier.padding(horizontal = 10.dp), { Spacer(Modifier.size(20.dp)) }, { Label("System", it, Muted, bold = true) }, {
                Label(s.from.label, it, s.from.color, bold = true)
            }) { Label(s.to.label, it, s.to.color, bold = true) }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(plans, key = { "${it.system}/${it.file}" }) { plan ->
                    EmulatorRow(plan, plan in overlay.picks, s) { vm.pickEmulators(if (plan in overlay.picks) overlay.picks - plan else overlay.picks + plan) }
                }
            }
            if (s.to == FrontEnd.ESDE && overlay.picks.isNotEmpty()) Warning("Close ES-DE before copying, or it may change them back.")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (overlay.picks.isNotEmpty()) Action("Copy ${overlay.picks.size}") { vm.copyEmulators() }
        if (copyable.isNotEmpty()) {
            val all = overlay.picks.containsAll(copyable)
            Action(if (all) "Select none" else "Select all", primary = false) { vm.pickEmulators(if (all) emptySet() else copyable) }
        }
        Action("Close", Modifier.focusRequester(first), primary = false) { vm.back() }
    }
}

@Composable
private fun EmulatorRow(plan: EmulatorPlan, on: Boolean, s: UiState, onClick: () -> Unit) {
    val color = s.to.color
    Columns(
        Modifier.press(enabled = plan.copyable, role = Role.Checkbox, onClick = onClick).background(Raised).alpha(if (plan.copyable) 1f else 0.5f).padding(10.dp, 8.dp),
        {
            if (!plan.copyable) Spacer(Modifier.size(20.dp))
            else Box(Modifier.size(20.dp).clip(Soft).background(if (on) color else Ground).border(1.dp, if (on) color else Muted, Soft), Alignment.Center) {
                if (on) Label("✓", color = Ground, size = 12, bold = true)
            }
        },
        { Label(plan.file?.substringBeforeLast('.') ?: plan.system, it.padding(start = if (plan.file == null) 0.dp else 8.dp), bold = plan.file == null, lines = 2) },
        { Label(plan.from.label, it, lines = 2) },
    ) {
        Label(if (plan.to == null && !plan.same) "Doesn't have it" else plan.now?.label ?: if (plan.file == null) "Not set" else "Same as system", it, Muted, lines = 2)
    }
}

@Composable
private fun Columns(
    modifier: Modifier, tick: @Composable () -> Unit, name: @Composable (Modifier) -> Unit, from: @Composable (Modifier) -> Unit, to: @Composable (Modifier) -> Unit,
) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    tick()
    listOf(name, from, to).forEach { it(Modifier.weight(1f)) }
}
