package app.amethyst.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amethyst.R
import app.amethyst.ui.theme.AmberPalette
import app.amethyst.ui.theme.AmberShapes

/*
 * The settings language, shared by the list and every page behind it, as Android's own
 * settings draw it: groups under a small label in plain case, each row a segment of its own
 * (a thin gap of the page between them, the group's ends rounded), a plain icon and no tinted
 * tile, one line of state, no chevron - a row that opens a page needs none. A main switch for a
 * feature that is on or off as a whole; longer explanations folded behind "Learn more".
 */

/** Space between the screen edge and a group's surface. */
internal val PageGutter = 16.dp

/** Space between a group's edge and what is in it; labels and notes line up with it. */
private val Inset = 20.dp

/** The gap of page between two rows of a group, which makes each row a segment of its own. */
private val SegmentGap = 2.dp

/**
 * One group of a page: an optional small [label] and one-line [note] over a rounded surface
 * holding the rows. Rows sit edge to edge on it, separated by [RowDivider]. No fold with a
 * longer explanation: what a group needs said fits its note; the rest is not said.
 */
@Composable
fun SettingsGroup(
    label: String?,
    modifier: Modifier = Modifier,
    note: String? = null,
    noteColor: Color = AmberPalette.Muted,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        if (label != null || note != null || trailing != null) {
            Column(
                Modifier.padding(horizontal = Inset).padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (label != null || trailing != null) GroupLabel(label.orEmpty(), trailing = trailing)
                if (note != null) Hint(note, noteColor)
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(AmberShapes.Card)
                .background(AmberPalette.Surface),
            content = content,
        )
    }
}

/**
 * A group whose content is not a list of rows - choices, sliders, a field: the same surface,
 * with the content padded and spaced inside it.
 */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsGroup(title, modifier, note = subtitle, trailing = trailing) {
        Column(
            Modifier.padding(Inset),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

/**
 * One row of a group that leads somewhere: a plain leading [icon] (or any [leading], such as an
 * app icon), the title and ONE line of [summary] - no chevron, as in Android's settings. Without
 * [onClick] it is a plain row, its [trailing] doing the acting. [below] adds a line of its
 * own under the summary, such as a trust badge; a row that states facts rather than settings
 * lets its summary run to [summaryMaxLines].
 */
@Composable
fun NavRow(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    titleColor: Color = AmberPalette.Text,
    summaryColor: Color = AmberPalette.Muted,
    summaryMaxLines: Int = 1,
    below: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Inset, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null -> IconTile(icon)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = RowTitle, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (summary != null) {
                Text(summary, style = RowSummary, color = summaryColor, maxLines = summaryMaxLines, overflow = TextOverflow.Ellipsis)
            }
            below?.invoke()
        }
        trailing?.invoke()
    }
}

/** A row's title and its line of state: a size larger than body text, as Android's settings. */
private val RowTitle @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp)
private val RowSummary @Composable get() = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp)

/**
 * What a row is about, before its words: the icon alone in the text's colour, a little softer.
 * Not on a tinted tile - the same amber square before every row was the app's most generic look.
 */
@Composable
fun IconTile(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = AmberPalette.Text.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
}

/** A step's number in a quiet round, for "do this, then that" lists. */
@Composable
fun NumberTile(number: Int) {
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(AmberPalette.Elevated),
        contentAlignment = Alignment.Center,
    ) {
        Text("$number", style = MaterialTheme.typography.titleSmall, color = AmberPalette.Text)
    }
}

/** A line under a group, lined up with its label, with a small [icon] in front. */
@Composable
fun GroupFootnote(text: String, icon: ImageVector, modifier: Modifier = Modifier, color: Color = AmberPalette.Muted) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Inset)
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.padding(top = 1.dp).size(16.dp))
        Hint(text, color)
    }
}

/** What parts two rows of a group: a thin gap of the page, so each row stands as a segment. */
@Composable
fun RowDivider() = Spacer(Modifier.fillMaxWidth().height(SegmentGap).background(AmberPalette.Background))

/** Something that cannot be undone, alone in its own group at the bottom of a page. */
@Composable
fun DangerAction(label: String, onClick: () -> Unit) {
    SettingsGroup(label = null) {
        NavRow(label, summary = null, titleColor = AmberPalette.Error, trailing = null, onClick = onClick)
    }
}

/**
 * The switch at the top of a page whose feature is on or off as a whole: a large rounded row,
 * the switch alone saying on or off - no tinted card. The whole row toggles.
 */
@Composable
fun MainSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(MainSwitchShape)
            .background(AmberPalette.Surface)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = RowTitle.copy(fontSize = 19.sp, lineHeight = 24.sp), color = AmberPalette.Text)
            if (summary != null) Text(summary, style = RowSummary, color = AmberPalette.Muted)
        }
        AmberSwitch(checked)
    }
}

private val MainSwitchShape = RoundedCornerShape(28.dp)

/** A setting that is on or off, with an optional short line under it. The whole row toggles. */
@Composable
fun ToggleRow(
    label: String,
    description: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AmberShapes.Inner)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = RowTitle, color = AmberPalette.Text)
            if (description != null) Text(description, style = RowSummary, color = AmberPalette.Muted)
        }
        AmberSwitch(checked)
    }
}

/** The switch itself; its row does the toggling, so it takes no clicks of its own. */
@Composable
internal fun AmberSwitch(checked: Boolean) {
    Switch(
        checked = checked,
        onCheckedChange = null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = AmberPalette.Background,
            checkedTrackColor = AmberPalette.Primary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = AmberPalette.Muted,
            // Not the card's own colour: on the main switch's card the track vanished.
            uncheckedTrackColor = AmberPalette.Outline,
            // The track alone barely shows on a card; its edge says there is a switch.
            uncheckedBorderColor = AmberPalette.Control,
        ),
    )
}

/** An explanation longer than a line or two, one tap away instead of in the way. */
@Composable
fun LearnMore(text: String, modifier: Modifier = Modifier, label: String = stringResource(R.string.learn_more)) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .padding(top = 4.dp)
                .clip(AmberShapes.Button)
                .clickable { open = !open }
                .foldState(open)
                .padding(horizontal = Inset, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = AmberPalette.Primary)
            ExpandChevron(open, AmberPalette.Primary)
        }
        Unfold(open) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = AmberPalette.Muted,
                modifier = Modifier.padding(horizontal = Inset).padding(bottom = 8.dp),
            )
        }
    }
}

/** What a fold row hides, shown and hidden with a quick fade - nothing slides far or bounces. */
@Composable
fun Unfold(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(FAST_MS)) + expandVertically(tween(FAST_MS)),
        exit = fadeOut(tween(FAST_MS)) + shrinkVertically(tween(FAST_MS)),
    ) {
        content()
    }
}

/** Tells a screen reader whether a row that folds something away is open. */
fun Modifier.foldState(open: Boolean): Modifier = composed {
    val state = stringResource(if (open) R.string.expanded else R.string.collapsed)
    semantics { stateDescription = state }
}

/** Points down while folded and up while open. */
@Composable
fun ExpandChevron(expanded: Boolean, color: Color = AmberPalette.Muted) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(FAST_MS), label = "chevron")
    Canvas(
        Modifier
            .size(24.dp)
            .padding(7.dp)
            .rotate(rotation),
    ) {
        val path = Path().apply {
            moveTo(0f, size.height * 0.3f)
            lineTo(size.width / 2, size.height * 0.75f)
            lineTo(size.width, size.height * 0.3f)
        }
        drawPath(path, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun ChevronRight() {
    val color = AmberPalette.Muted
    Canvas(
        Modifier
            .size(24.dp)
            .padding(7.dp),
    ) {
        val path = Path().apply {
            moveTo(size.width * 0.3f, 0f)
            lineTo(size.width * 0.75f, size.height / 2)
            lineTo(size.width * 0.3f, size.height)
        }
        drawPath(path, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
    }
}
