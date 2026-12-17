package app.amethyst.ui

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.amethyst.core.privacy.TrustLevel
import app.amethyst.ui.theme.AmberPalette
import app.amethyst.ui.theme.AmberShapes
import app.amethyst.ui.theme.badgeColor
import app.amethyst.ui.theme.badgeLabel

/** Quick, plain transitions everywhere: nothing on screen bounces or overshoots. */
internal const val FAST_MS = 150

@Composable
fun StatusRow(
    label: String,
    description: String,
    done: Boolean,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StatusDot(done)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = AmberPalette.Text,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = AmberPalette.Muted,
            )
        }
        AnimatedVisibility(visible = !done && actionLabel != null, enter = fadeIn(), exit = fadeOut()) {
            GhostButton(text = actionLabel.orEmpty(), onClick = onAction)
        }
    }
}

/** An empty ring that fills amber and shows a tick when the step is done. */
@Composable
internal fun StatusDot(done: Boolean) {
    val fill by animateColorAsState(
        if (done) AmberPalette.Primary else Color.Transparent,
        tween(FAST_MS),
        label = "dotFill",
    )
    val tick by animateFloatAsState(if (done) 1f else 0f, tween(250), label = "tick")
    val ring = AmberPalette.Outline
    val onFill = AmberPalette.Background
    Canvas(Modifier.size(22.dp)) {
        drawCircle(fill)
        if (!done) {
            drawCircle(ring, style = Stroke(1.5.dp.toPx()))
        }
        if (tick > 0f) {
            val path = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.67f)
                lineTo(size.width * 0.72f, size.height * 0.36f)
            }
            val measure = PathMeasure().apply { setPath(path, false) }
            val partial = Path()
            measure.getSegment(0f, measure.length * tick, partial, true)
            drawPath(partial, onFill, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** The main action: solid amber with dark text. One per section at most. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = AmberShapes.Button,
        colors = ButtonDefaults.buttonColors(
            containerColor = AmberPalette.Primary,
            contentColor = AmberPalette.Background,
            disabledContainerColor = AmberPalette.Elevated,
            disabledContentColor = AmberPalette.Muted,
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A secondary action: just the words, in amber. */
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = AmberPalette.Primary,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = AmberShapes.Button,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        modifier = modifier,
    ) {
        Text(text, color = if (enabled) color else AmberPalette.Muted, style = MaterialTheme.typography.labelLarge)
    }
}

/** A plain icon button for the top bar, drawing its own glyph. */
@Composable
fun IconAction(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    glyph: androidx.compose.ui.graphics.drawscope.DrawScope.(Color) -> Unit,
) {
    Box(
        modifier = modifier
            .size(ICON_ACTION_SIZE)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        val ink = AmberPalette.Text
        Canvas(Modifier.size(22.dp)) { glyph(ink) }
    }
}

/** An [IconAction]'s size: the smallest a finger hits reliably, the glyph inside as small as ever. */
val ICON_ACTION_SIZE = 48.dp

/**
 * "Settings" as two sliders - a line each with its knob - drawn so no icon library is needed.
 * (A hand-drawn gear came out as a sun.)
 */
val GearGlyph: androidx.compose.ui.graphics.drawscope.DrawScope.(Color) -> Unit = { color ->
    val stroke = 1.8.dp.toPx()
    val knob = size.width * 0.13f
    fun slider(y: Float, at: Float) {
        val x = size.width * at
        drawLine(color, Offset(size.width * 0.08f, y), Offset(x - knob, y), stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(x + knob, y), Offset(size.width * 0.92f, y), stroke, cap = StrokeCap.Round)
        drawCircle(color, radius = knob, center = Offset(x, y), style = Stroke(stroke))
    }
    slider(size.height * 0.3f, 0.64f)
    slider(size.height * 0.7f, 0.36f)
}

/** Arrow pointing left, for "back". */
val BackGlyph: androidx.compose.ui.graphics.drawscope.DrawScope.(Color) -> Unit = { color ->
    val stroke = 1.8.dp.toPx()
    val path = Path().apply {
        moveTo(size.width * 0.62f, size.height * 0.18f)
        lineTo(size.width * 0.3f, size.height * 0.5f)
        lineTo(size.width * 0.62f, size.height * 0.82f)
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
}

/**
 * Where a dictation was processed: a coloured dot and the words, nothing around them. [detail]
 * follows on the same line.
 */
@Composable
fun TrustBadge(level: TrustLevel, modifier: Modifier = Modifier, detail: String? = null) {
    val color = level.badgeColor()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(color, CircleShape),
        )
        Text(
            text = listOfNotNull(level.badgeLabel(), detail).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = AmberPalette.Muted,
        )
    }
}

@Composable
fun Hint(text: String, color: Color = AmberPalette.Muted, modifier: Modifier = Modifier) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, modifier = modifier)
}

/**
 * A thin progress line: filled to [fraction], or - null, while how far is not known - a short
 * piece running along it, so it never looks stuck. With "Remove animations" on, that piece stands
 * still at the start. Screen readers hear it as progress either way.
 */
@Composable
fun ProgressLine(fraction: Float?, modifier: Modifier = Modifier) {
    val track = modifier
        .fillMaxWidth()
        .height(3.dp)
        .clip(AmberShapes.Pill)
        .background(AmberPalette.Outline)
    val ink = AmberPalette.Primary
    if (fraction == null) {
        val moving = remember { ValueAnimator.areAnimatorsEnabled() }
        val sweep = if (moving) {
            rememberInfiniteTransition(label = "progress").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(INDETERMINATE_MS, easing = LinearEasing)),
                label = "sweep",
            )
        } else {
            null
        }
        // Read while drawing only: the line moves without recomposing anything.
        Canvas(track.progressSemantics()) {
            val piece = size.width * INDETERMINATE_PIECE
            val at = sweep?.value ?: return@Canvas drawRect(ink, size = Size(piece, size.height))
            drawRect(ink, topLeft = Offset(-piece + (size.width + piece) * at, 0f), size = Size(piece, size.height))
        }
        return
    }
    val animated by animateFloatAsState(fraction, tween(250), label = "progress")
    Box(track.progressSemantics(fraction.coerceIn(0f, 1f))) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(animated.coerceIn(0.02f, 1f))
                .clip(AmberShapes.Pill)
                .background(ink),
        )
    }
}

/** How long the running piece of a [ProgressLine] takes from one end to the other, and how long it is. */
private const val INDETERMINATE_MS = 1_100
private const val INDETERMINATE_PIECE = 0.35f

/**
 * A choice among a few, with an optional note; the chosen one is filled amber - and said to be
 * selected, not only coloured, for a screen reader.
 */
@Composable
fun ChoiceChip(label: String, note: String?, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            // As tall as a finger needs, the words as small as before.
            .heightIn(min = 48.dp)
            .clip(AmberShapes.Inner)
            .background(if (on) AmberPalette.Primary else AmberPalette.Surface)
            .selectable(selected = on, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (on) AmberPalette.Background else AmberPalette.Text,
        )
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = if (on) AmberPalette.Background.copy(alpha = 0.7f) else AmberPalette.Muted,
            )
        }
    }
}

/**
 * One choice of a list: a radio, a label and an optional note, all in one column so a long
 * list reads top to bottom. The whole row picks it; [trailing] holds a secondary action.
 */
@Composable
fun RadioRow(
    label: String,
    note: String?,
    selected: Boolean,
    onSelect: () -> Unit,
    noteColor: Color = AmberPalette.Muted,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(AmberShapes.Inner)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = AmberPalette.Primary,
                unselectedColor = AmberPalette.Control,
            ),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = AmberPalette.Text)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = noteColor)
        }
        trailing?.invoke(this)
    }
}

/** A small heading over a run of rows inside a section or a list. */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Plain case, as Android's settings: capitals over every group read as a template.
        Text(text, style = MaterialTheme.typography.titleSmall, color = AmberPalette.Muted)
        trailing?.invoke(this)
    }
}

/**
 * A few days as thin columns, today in amber, the rest in outline grey: one glance at the
 * week, no axes. Empty days keep a dot so the rhythm stays readable.
 */
@Composable
fun DayBars(values: List<Int>, modifier: Modifier = Modifier) {
    val top = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val today = AmberPalette.Primary
    // The other days in amber too, at low strength: grey bars on a grey ground barely showed.
    val earlier = AmberPalette.Primary.copy(alpha = 0.35f)
    Canvas(modifier.fillMaxWidth().height(56.dp)) {
        val gap = 6.dp.toPx()
        val width = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, value ->
            val x = i * (width + gap)
            val color = if (i == values.lastIndex) today else earlier
            val h = if (value == 0) 2.dp.toPx() else (size.height * value / top).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - h),
                size = androidx.compose.ui.geometry.Size(width, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
            )
        }
    }
}

/** A label with a bar for its share and the number beside it, for "words per app". */
@Composable
fun ShareBar(label: String, value: String, fraction: Float, color: Color = AmberPalette.Primary) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = AmberPalette.Text, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = AmberPalette.Muted)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(AmberPalette.Outline),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

/** One big number with a small label under it. */
@Composable
fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = AmberPalette.Text)
        Text(label, style = MaterialTheme.typography.bodySmall, color = AmberPalette.Muted)
    }
}
