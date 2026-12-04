package app.coverrelay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.coverrelay.UiState
import app.coverrelay.core.ArtKind
import app.coverrelay.core.FrontEnd
import app.coverrelay.core.GamePlan
import java.io.File

/** The focused game's artwork, large: what it has now beside what is being copied over. */
@Composable
fun Showcase(s: UiState, modifier: Modifier = Modifier) {
    val game = s.game
    if (game == null) {
        Box(modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            if (!s.access || !s.ready) Logo(Modifier.fillMaxWidth(0.8f).aspectRatio(5.5f))
            else if (s.scanning) Reading(s)
            else Label("Nothing to copy", color = Muted, size = 20)
        }
        return
    }
    Box(modifier.fillMaxSize()) {
        (s.source(game, ArtKind.HERO) ?: game.existing?.file(ArtKind.HERO))?.let { Art(it, null, Modifier.fillMaxSize(), ContentScale.Crop) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x9912171A), Color(0xF212171A)))))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Column {
                Label(game.target.name, size = 22, bold = true, lines = 2)
                Label(game.target.system, color = Muted)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                Side(s.from, if (s.ticked(game).isEmpty()) "has now" else "copying from", { s.source(game, it) }, Modifier.weight(1f))
                Side(s.to, "has now", { game.existing?.file(it) }, Modifier.weight(1f))
            }
            Label(describe(game, s), color = s.to.color, bold = true, lines = 2)
        }
    }
}

/** Live counts, so a slow read never looks stuck. */
@Composable
fun Reading(s: UiState) {
    Box(Modifier.fillMaxSize().padding(12.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 440.dp), Arrangement.spacedBy(10.dp)) {
            Label(if (s.reading) "Reading artwork" else "Matching games", size = 20, bold = true)
            LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primary, Raised)
            (s.steps + listOfNotNull(s.matching)).forEach { step ->
                Row(Modifier.fillMaxWidth()) {
                    Label(step.label, Modifier.weight(1f), if (step.count > 0 || step.done) Ink else Muted)
                    Label(if (step.done) (if (step.count > 0) "%,d  ✓".format(step.count) else "✓") else if (step.count > 0) "%,d".format(step.count) else "", color = if (step.done) Muted else Ink, bold = !step.done)
                }
            }
            Label("Art is shown straight from its own folders. Nothing is copied until you choose to.", color = Muted, size = 12, lines = 3)
        }
    }
}

@Composable
private fun Side(frontEnd: FrontEnd, caption: String, art: (ArtKind) -> File?, modifier: Modifier) {
    Column(modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Color(0xCC1C2327)).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(frontEnd.label, color = frontEnd.color, bold = true)
            Label(caption, color = Muted)
        }
        Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Slot("icon", art(ArtKind.ICON), Modifier.weight(1f).fillMaxHeight())
            Slot("logo", art(ArtKind.LOGO), Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.weight(0.7f).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Slot("hero", art(ArtKind.HERO), Modifier.weight(1f).fillMaxHeight())
            Slot("screenshot", art(ArtKind.SCREENSHOT), Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
fun Slot(name: String, file: File?, modifier: Modifier) {
    Box(modifier.clip(Soft).background(if (file == null) Raised.copy(alpha = 0.6f) else Color.Transparent), Alignment.Center) {
        if (file == null) Label("No $name", Modifier.padding(4.dp), Muted, 12)
        else Art(file, name, Modifier.fillMaxSize(), ContentScale.Fit)
    }
}

fun describe(game: GamePlan, s: UiState): String {
    val items = s.ticked(game)
    if (items.isEmpty()) return if (game.source.art.isEmpty()) "Only in ${s.to.label}" else if (game.options.all { it.replaces.isNotEmpty() }) "Nothing missing" else
        "${s.to.label} is missing ${game.options.filter { it.replaces.isEmpty() }.joinToString(", ") { it.kind.label.lowercase() }}"
    fun names(replacing: Boolean) = items.filter { (it.replaces.isNotEmpty() && it.keepAs.isEmpty()) == replacing }.joinToString(", ") { it.kind.label.lowercase() }
    return listOfNotNull(
        names(false).takeIf { it.isNotEmpty() }?.let { "Adds $it" },
        names(true).takeIf { it.isNotEmpty() }?.let { "Replaces $it" },
    ).joinToString(". ")
}
