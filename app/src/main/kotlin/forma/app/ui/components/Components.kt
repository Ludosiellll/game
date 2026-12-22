package forma.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.LinePaint
import forma.app.ui.theme.T
import forma.app.ui.theme.labelText
import forma.app.ui.theme.numText
import forma.core.text.Ru

/** Card surface in the current look. */
@Composable
fun FCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    outline: Color? = null,
    fill: Color? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    gap: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Minimal: a section under a hairline, on the page itself, unless it is meant to stand out (an outline).
    if (F.shape.flat && outline == null) {
        var m = modifier.fillMaxWidth()
        if (fill != null && fill != F.c.surface) m = m.clip(RoundedCornerShape(F.shape.radiusSmall)).background(fill)
        if (onClick != null) m = m.clickable(onClick = onClick)
        Column(m) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(F.c.line))
            val inner = if (fill != null && fill != F.c.surface) padding else if (gap == 0.dp) PaddingValues() else PaddingValues(top = 14.dp, bottom = 6.dp)
            CompositionLocalProvider(LocalInCard provides true) {
                Column(Modifier.padding(inner), verticalArrangement = Arrangement.spacedBy(gap), content = content)
            }
        }
        return
    }
    val shape = RoundedCornerShape(F.shape.radius)
    val border = when {
        outline != null -> BorderStroke(if (F.shape.border > 0.dp) F.shape.border else 1.dp, outline)
        F.shape.border > 0.dp -> BorderStroke(F.shape.border, F.c.line)
        F.c.dark -> BorderStroke(1.dp, F.c.line)
        else -> null
    }
    var m = modifier.fillMaxWidth().clip(shape).background(fill ?: F.c.surface)
    if (border != null) m = m.border(border, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    CompositionLocalProvider(LocalInCard provides true) {
        Column(m.padding(padding), verticalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

/** Inside a card a [SectionLabel] is a small caption of that card; on the page it is the heading of what follows. */
private val LocalInCard = staticCompositionLocalOf { false }

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = F.c.accent,
    textColor: Color = F.c.onAccent,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 54.dp,
) {
    val shape = if (F.shape.pill) RoundedCornerShape(50) else RoundedCornerShape(F.shape.radiusSmall)
    var m = modifier.heightIn(min = height).clip(shape).background(if (enabled) color else F.c.surface2)
    if (F.shape.border > 0.dp) m = m.border(F.shape.border, F.c.line, shape)
    Row(
        m.clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (enabled) textColor else F.c.text3, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        if (F.type.mega) {
            // Minimal: the words as they are, bold on the pill (spaced capitals read as machine-made, 23 November).
            Text(
                labelText(text),
                style = T.body(16.sp, FontWeight.ExtraBold).copy(color = if (enabled) textColor else F.c.text3),
                // Two lines with large text on a narrow phone: the button grows, the words are not cut.
                maxLines = 2, textAlign = TextAlign.Center,
            )
            return@Row
        }
        Text(
            if (F.type.capsTitles) text.uppercase() else text,
            style = T.body(16.sp, FontWeight.ExtraBold).copy(
                color = if (enabled) textColor else F.c.text3,
                fontFamily = if (F.type.capsTitles) F.type.display else F.type.text,
                fontWeight = if (F.type.capsTitles) FontWeight.Black else FontWeight.ExtraBold,
                fontSize = if (F.type.capsTitles) 28.sp else 16.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = F.c.text, height: Dp = 44.dp) {
    val shape = if (F.shape.pill) RoundedCornerShape(50) else RoundedCornerShape(F.shape.radiusSmall)
    Box(
        modifier.heightIn(min = height).clip(shape)
            .border(if (F.shape.border > 0.dp) F.shape.border else 1.dp, if (F.shape.border > 0.dp) F.c.line else F.c.line, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = T.body(14.sp, FontWeight.Bold).copy(color = color, textAlign = TextAlign.Center)
        // One word gets smaller rather than breaking in the middle («ПОДРОБН-ЕЕ» with large text); several words wrap.
        if (text.any { it == ' ' }) Text(labelText(text), style = style)
        else BasicText(labelText(text), style = style, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = 0.5.sp))
    }
}

/** Round icon button with a description for screen readers. */
@Composable
fun RoundIcon(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, fill: Color? = null, tint: Color = F.c.text) {
    val shape = if (F.shape.pill) CircleShape else RoundedCornerShape(F.shape.radiusSmall)
    var m = modifier.size(size).clip(shape)
    m = if (fill != null) m.background(fill) else m.border(if (F.shape.border > 0.dp) F.shape.border else 1.dp, F.c.line, shape)
    Box(m.clickable(role = Role.Button, onClickLabel = description, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = tint, modifier = Modifier.size(size * 0.45f))
    }
}

/** How a chip behaves for screen readers: one of a group, one of several to tick, or a plain action. */
enum class ChipKind { RADIO, TOGGLE, ACTION }

@Composable
fun Chip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minWidth: Dp = 44.dp,
    kind: ChipKind = ChipKind.RADIO,
) {
    val shape = if (F.shape.pill) RoundedCornerShape(50) else RoundedCornerShape(F.shape.radiusSmall)
    val bg = if (selected) F.c.text else Color.Transparent
    val fg = if (selected) F.c.bg else F.c.text
    val interaction = when (kind) {
        ChipKind.RADIO -> Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        ChipKind.TOGGLE -> Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
        ChipKind.ACTION -> Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Box(
        modifier.heightIn(min = 44.dp).widthIn(min = minWidth).clip(shape).background(bg)
            .border(if (F.shape.border > 0.dp) F.shape.border else 1.dp, if (selected) F.c.text else F.c.line, shape)
            .then(interaction).padding(horizontal = if (minWidth == 0.dp) 4.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val st = T.number(15.sp, FontWeight.Bold).copy(color = fg)
        // Never cut: a label that does not fit (day names on a narrow phone, "Регулярно") shrinks a little.
        BasicText(numText(text, st), style = st, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 15.sp, stepSize = 1.sp))
    }
}

/**
 * The name of a part of the screen. On the page of «Минимализм» a heading one reads from arm's length, set apart by size
 * and space (22 December: grey 11 sp captions, now over the line, now under it, held the screens together); inside a card,
 * and in the other looks, a small caption.
 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    if (F.shape.flat && !LocalInCard.current) {
        Text(text, style = T.heading().copy(color = color ?: F.c.text), modifier = modifier.padding(top = 10.dp).semantics { heading() })
    } else {
        Text(labelText(text), style = T.label().copy(color = color ?: F.c.text2), modifier = modifier)
    }
}

/**
 * How far along one is, as a row of pieces ([of] of them): done ones white, the one at hand in the accent ([now]), the
 * rest faint. Read without reading: set 2 of 3, week 2 of 4.
 */
@Composable
fun Segments(done: Int, of: Int, modifier: Modifier = Modifier, now: Boolean = false) {
    if (of !in 1..12) return
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(of) { i ->
            val color = when { i < done -> F.c.text; now && i == done -> F.c.accent; else -> F.c.line }
            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

/** A heading and its block, close together: the heading, a hairline, the content; [side]: a short fact at its right. */
@Composable
fun Section(title: String, gap: Dp = 12.dp, modifier: Modifier = Modifier, side: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (side == null) SectionLabel(title)
        else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel(title, Modifier.weight(1f))
            Text(side, style = T.secondary(13.sp))
        }
        FCard(gap = gap, content = content)
    }
}

@Composable
fun StatTile(label: String, value: String, sub: String?, color: Color, modifier: Modifier = Modifier) {
    if (F.shape.flat) {
        // A figure with no box: under a heavy rule in the minimal looks, bare where the lines carry the page.
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (F.look.lines == null) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(F.c.text))
                Spacer(Modifier.height(6.dp))
            }
            BasicText(labelText(label), style = T.label(), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = T.label().fontSize, stepSize = 0.5.sp))
            val st = T.number(26.sp).copy(color = color)
            BasicText(numText(value, st), style = st, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 26.sp, stepSize = 1.sp))
            if (sub != null) Text(sub, style = T.secondary(13.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    FCard(modifier, padding = PaddingValues(12.dp), gap = 2.dp, fill = F.c.surface) {
        Text(label, style = T.secondary(13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val st = T.number(24.sp).copy(color = color)
        // "1:45:30" in a third of a narrow screen: smaller, not cut.
        BasicText(numText(value, st), style = st, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 24.sp, stepSize = 1.sp))
        if (sub != null) Text(sub, style = T.secondary(12.sp).copy(color = F.c.text3), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Room the − and + buttons and the padding take in a [Stepper]; the rest is the number's. */
private val StepperChrome = 46.dp * 2 + 8.dp

/** Value with − and + buttons around it; big targets for gym fingers. */
@Composable
fun Stepper(
    value: String,
    unit: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
    minusLabel: String = "Меньше",
    plusLabel: String = "Больше",
    onLongValue: (() -> Unit)? = null,
    paint: LinePaint? = null,
) {
    val shape = RoundedCornerShape(if (paint != null) F.shape.radiusSmall else F.shape.radiusSmall + 2.dp)
    var m = modifier.clip(shape).background(paint?.shade ?: F.c.surface2)
    if (F.shape.border > 0.dp && paint == null) m = m.border(F.shape.border, F.c.line, shape)
    Row(m.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        StepButton(Ic.minus, minusLabel, onMinus, paint)
        ValueBox(value, unit, Modifier.weight(1f), onLongValue, paint)
        StepButton(Ic.plus, plusLabel, onPlus, paint)
    }
}

/** One stepper of a [StepperGroup]: the widest value and unit it will show, and the stepper drawn with the given modifier. */
class StepperSlot(val widest: String, val widestUnit: String, val content: @Composable (Modifier) -> Unit)

/**
 * Steppers side by side when every number fits beside its buttons at a readable size, one under the other when not:
 * on a 360 dp phone or with a large system font "47,5" must never be cut to "47,". [StepperSlot.widest] keeps the
 * choice steady while the value changes, so a button never jumps away from the finger pressing it.
 */
@Composable
fun StepperGroup(slots: List<StepperSlot>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val number = T.number(16.sp)
    val label = T.label()
    val units = slots.map { labelText(it.widestUnit) }
    val gap = 8.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val needs = slots.mapIndexed { i, s ->
            val text = maxOf(measurer.measure(s.widest, number, maxLines = 1).size.width, measurer.measure(units[i], label, maxLines = 1).size.width)
            with(density) { text.toDp() } + StepperChrome
        }
        if (needs.fold(gap * (slots.size - 1)) { a, b -> a + b } <= maxWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                slots.forEachIndexed { i, s -> s.content(Modifier.weight(needs[i].value)) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                slots.forEach { it.content(Modifier.fillMaxWidth()) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ValueBox(value: String, unit: String, modifier: Modifier, onLong: (() -> Unit)?, paint: LinePaint?) {
    var m = modifier
    if (onLong != null) m = m.combinedClickable(onClick = onLong, onLongClick = onLong)
    Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
        // "102,5" must fit between the buttons on a narrow phone: shrink instead of clipping.
        BasicText(
            value, style = T.number(28.sp).copy(color = paint?.ink ?: F.c.text), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 28.sp, stepSize = 1.sp),
        )
        // "повт" on one line, never "пов / т".
        val label = if (paint != null) T.body(13.sp, FontWeight.SemiBold).copy(color = paint.ink) else T.label()
        BasicText(
            if (paint != null) unit else labelText(unit), style = label, maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = if (paint != null) 13.sp else 11.sp, stepSize = 0.5.sp),
        )
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: () -> Unit, paint: LinePaint?) {
    val shape = if (F.shape.pill) RoundedCornerShape(12.dp) else RoundedCornerShape(F.shape.radiusSmall)
    Box(
        Modifier.size(width = 46.dp, height = if (paint != null) 66.dp else 48.dp).clip(shape).background(if (paint != null) Color.Transparent else if (F.c.dark) F.c.line else if (F.shape.flat) F.c.surface2 else F.c.surface)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = paint?.ink ?: F.c.text, modifier = Modifier.size(20.dp)) }
}

/** The way back: a plain arrow on the flat looks (a ring round every arrow is one shape more), a round button on the others. */
@Composable
fun BackButton(onBack: () -> Unit) = 
    // Its sign stands at the page's edge and the title near it; the finger's 44 dp reach further, past both.
    PlainIcon(Ic.back, "Назад", onBack, if (F.shape.flat) Modifier.width(24.dp).height(44.dp) else Modifier)

/** A sign to press: bare on the flat looks, in a ring on the others. */
@Composable
fun PlainIcon(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (!F.shape.flat) return RoundIcon(icon, description, onClick, modifier, size = 42.dp)
    Box(
        modifier.requiredSize(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = F.c.text, modifier = Modifier.size(24.dp)) }
}

@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) BackButton(onBack)
        Column(Modifier.weight(1f)) {
            // Two lines: a long title wraps between words instead of losing its end («Лёгкий бег · 28 мин + 6 ускорений»
            // was cut at «+ 6…»); the ellipsis only past the second line.
            Text(
                if (F.type.mega) title.uppercase() else title,
                style = if (F.shape.flat) T.title(22.sp) else T.body(17.sp, FontWeight.ExtraBold), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) Text(subtitle, style = T.secondary(13.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Segmented tabs: one selected option out of a few. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val outer = if (F.shape.pill) RoundedCornerShape(50) else RoundedCornerShape(F.shape.radiusSmall)
    var m = modifier.fillMaxWidth().clip(outer).background(F.c.surface)
    if (F.shape.border > 0.dp) m = m.border(F.shape.border, F.c.line, outer)
    Row(m.padding(4.dp)) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            Box(
                Modifier.weight(1f).height(44.dp).clip(outer).background(if (sel) F.c.accent else Color.Transparent)
                    .selectable(selected = sel, role = Role.Tab, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                // "Нагрузка" in a quarter of a narrow phone with a large font: smaller, not cut.
                BasicText(
                    labelText(o), Modifier.padding(horizontal = 4.dp),
                    style = T.body(13.sp, if (sel) FontWeight.ExtraBold else FontWeight.SemiBold).copy(color = if (sel) F.c.onAccent else F.c.text2),
                    maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
                )
            }
        }
    }
}

@Composable
fun Banner(text: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = Ic.info, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(if (F.shape.flat) F.shape.radiusSmall else F.shape.radiusSmall + 4.dp)
    // On the flat looks the sign alone has the colour: a tinted box of tinted words shouted over the session under it.
    var m = modifier.fillMaxWidth().clip(shape).background(if (F.shape.flat) F.c.surface2 else color.copy(alpha = if (F.c.dark) 0.16f else 0.12f))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Row(m.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, style = T.body(15.sp, FontWeight.SemiBold).copy(color = if (F.c.dark && !F.shape.flat) color else F.c.text), modifier = Modifier.weight(1f))
        if (onClick != null) Icon(Ic.chevron, null, tint = color, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(if (F.shape.border > 1.dp) 1.5.dp else 1.dp).background(F.c.line))
}

/** One row of a list: title, optional subtitle, trailing text, chevron when clickable. */
@Composable
fun ListRow(title: String, subtitle: String? = null, trailing: String? = null, icon: ImageVector? = null, iconTint: Color = F.c.text2, onClick: (() -> Unit)? = null) {
    var m = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Row(m.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Icon(icon, null, tint = iconTint, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(Ru.glue(title), style = T.body(16.sp, FontWeight.SemiBold))
            if (subtitle != null) Text(Ru.glue(subtitle), style = T.secondary(13.sp))
        }
        if (trailing != null) T.number(16.sp, FontWeight.Bold).let { Text(numText(trailing, it), style = it) }
        if (onClick != null) Icon(Ic.chevron, null, tint = F.c.text3, modifier = Modifier.size(16.dp))
    }
}

/** The row that opens and closes what is under it, for a caller that keeps the state itself ([Fold] keeps its own). */
@Composable
fun FoldRow(title: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = if (open) "Скрыть" else "Показать", onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = T.body(15.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        Icon(Ic.chevron, null, tint = F.c.text3, modifier = Modifier.size(16.dp).rotate(if (open) -90f else 90f))
    }
}

/** A line that opens and closes what is under it: explanations and rare things, one tap away. */
@Composable
fun Fold(title: String, modifier: Modifier = Modifier, gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(modifier) {
        Hairline()
        FoldRow(title, open) { open = !open }
        if (open) Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

/** Small coloured dot used for session kinds. */
@Composable
fun Dot(color: Color, size: Dp = 6.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** Text with numbers in the look's numbers face and units/letters in the text face. */
@Composable
fun NumText(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    /** Shrink to fit the width instead of being cut. */
    autoSize: TextAutoSize? = null,
) {
    if (autoSize == null) {
        Text(numText(text, style), style = style, modifier = modifier, textAlign = textAlign, maxLines = maxLines, overflow = overflow)
    } else {
        BasicText(
            numText(text, style), modifier, style = if (textAlign != null) style.copy(textAlign = textAlign) else style,
            overflow = overflow, maxLines = maxLines, autoSize = autoSize,
        )
    }
}

/**
 * A big title that never breaks inside a word. Denis: «ПРИСЕД / АНИЯ / СО / ШТАНГ / ОЙ» — a 34 sp capital name in a
 * narrow column cut its words. The font shrinks until the longest word fits the width (not below [minScale] of the
 * style), so lines break only between words.
 */
@Composable
fun FitTitle(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, minScale: Float = 0.5f) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        val bounded = constraints.hasBoundedWidth
        val scale = androidx.compose.runtime.remember(text, style, width, bounded) {
            if (!bounded || width <= 0) return@remember 1f
            val widest = text.split(' ', '\n').filter { it.isNotEmpty() }
                .maxOfOrNull { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } ?: 0
            if (widest <= width) 1f else (width.toFloat() / widest * 0.97f).coerceIn(minScale, 1f)
        }
        val fitted = if (scale == 1f) style else style.copy(
            fontSize = style.fontSize * scale,
            lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * scale else style.lineHeight,
        )
        Text(text, style = fitted)
    }
}
