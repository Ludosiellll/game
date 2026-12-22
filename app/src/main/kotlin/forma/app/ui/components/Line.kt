package forma.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.LinePaint
import forma.app.ui.theme.T
import forma.core.plan.Program

/*
 * «Маршрут» (22 December): a session is a line of its own colour, its exercises and the parts of a run are stops on it,
 * the one going on is opened in its place. The parts of that picture, shared by the main screen, the plan, the gym and
 * the run.
 */

/** The line of the gym session [templateId] of [program] in the current look; every run is one line, [runLine]. */
@Composable @ReadOnlyComposable
fun gymLine(program: Program?, templateId: String?): LinePaint = F.look.gym(templateId, program?.templates.orEmpty().map { it.id })

@Composable @ReadOnlyComposable
fun runLine(): LinePaint = F.look.run

/** The letter in a session's badge: its own («Верх · Б» — Б), else the first of its name («Низ» — Н). */
fun lineLetter(title: String): String =
    (title.substringAfterLast(" · ", "").takeIf { it.length == 1 } ?: title.trim().take(1)).uppercase()

/** The name beside the badge, without the letter the badge has: «Верх · Б» — «Верх». */
fun lineName(title: String): String = if (title.substringAfterLast(" · ", "").length == 1) title.substringBeforeLast(" · ") else title

/** The line ahead: not reached yet. */
val railAhead: Color @Composable @ReadOnlyComposable get() = lerp(F.c.bg, F.c.text, 0.2f)

/** The ring of a stop ahead. */
val ringAhead: Color @Composable @ReadOnlyComposable get() = lerp(F.c.bg, F.c.text, 0.42f)

/** From edge to edge of the screen: out of the page's side padding [side]. */
fun Modifier.bleed(side: Dp = 20.dp): Modifier = layout { m, c ->
    val s = side.roundToPx()
    val w = c.maxWidth + 2 * s
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, p.height) { p.place(-s, 0) }
}

/** The round sign of a session: its letter, or the runner when [letter] is null. */
@Composable
fun LineBadge(letter: String?, fill: Color, ink: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
        if (letter == null) Icon(Ic.run, null, tint = ink, modifier = Modifier.size(size * 0.66f))
        // A sign, not text to read: it does not grow with the system's letters out of its circle.
        else Text(letter, style = T.title((size.value * 0.56f / LocalDensity.current.fontScale).sp).copy(color = ink, fontWeight = FontWeight.Black))
    }
}

/** Where the line runs and how wide it is: [node] across a stop, [rail] across the line, [gap] from a stop to its name. */
private val LineNode = 24.dp
private val LineRail = 8.dp
private val LineGap = 14.dp

/** The line's middle, from the left edge of a stop's row. */
private val LineCentre = LineNode / 2

/** The piece of line behind something opened on it (the card of the current stop): [above] to its top half, [below] under. */
fun Modifier.onLine(above: Color?, below: Color?, node: Dp = LineNode, rail: Dp = LineRail): Modifier = drawBehind {
    val x = node.toPx() / 2
    val half = size.height / 2
    // Half a pixel over each end: rows of a fractional height left hairline gaps across the line.
    if (above != null && above == below) drawLine(above, Offset(x, -0.5f), Offset(x, size.height + 0.5f), rail.toPx())
    else {
        if (above != null) drawLine(above, Offset(x, -0.5f), Offset(x, half), rail.toPx())
        if (below != null) drawLine(below, Offset(x, half), Offset(x, size.height + 0.5f), rail.toPx())
    }
}

/**
 * A name and its figure at the right, or the figure under the name where the two do not fit: on a small phone with a large
 * font a word was broken in two to leave room for the figure («Подтягиван / ия»). [whole]: the name may not wrap either.
 */
@Composable
fun NameValue(modifier: Modifier = Modifier, gap: Dp = 10.dp, whole: Boolean = false, name: @Composable () -> Unit, value: @Composable () -> Unit) {
    Layout(listOf(name, value), modifier) { (n, v), c ->
        val g = gap.roundToPx()
        val max = c.maxWidth
        val nameNeeds = n.maxOfOrNull { if (whole) it.maxIntrinsicWidth(Constraints.Infinity) else it.minIntrinsicWidth(Constraints.Infinity) } ?: 0
        val valueNeeds = v.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
        // Beside each other also only while that is no taller than one under the other: «Жим вверх / в / тренажёре» was not.
        fun tall(l: List<androidx.compose.ui.layout.Measurable>, w: Int) = l.maxOfOrNull { it.minIntrinsicHeight(w) } ?: 0
        val beside = v.isEmpty() || nameNeeds + g + valueNeeds <= max &&
            tall(n, max - g - valueNeeds) <= tall(n, max) + tall(v, max)
        val vp = v.map { it.measure(Constraints(maxWidth = max)) }
        val vw = vp.maxOfOrNull { it.width } ?: 0
        val np = n.map { it.measure(Constraints(maxWidth = if (beside && vw > 0) max - g - vw else max)) }
        val nh = np.maxOfOrNull { it.height } ?: 0
        val vh = vp.maxOfOrNull { it.height } ?: 0
        val h = (if (beside) maxOf(nh, vh) else nh + vh).coerceAtLeast(c.minHeight)
        layout(max, h) {
            if (beside) {
                np.forEach { it.place(0, (h - it.height) / 2) }
                vp.forEach { it.place(max - it.width, (h - it.height) / 2) }
            } else {
                val top = (h - nh - vh) / 2
                np.forEach { it.place(0, top) }
                vp.forEach { it.place(0, top + nh) }
            }
        }
    }
}

/**
 * One stop: its [name] and the figure at the right ([value]). [mark] is the ring, or the whole circle with a tick when
 * [ticked]; [hole] — what shows inside it. [above] and [below]: the line to the stop before and the one after, null at
 * an end of the line.
 */
@Composable
fun Stop(
    name: String,
    value: String?,
    mark: Color,
    hole: Color,
    above: Color?,
    below: Color?,
    modifier: Modifier = Modifier,
    text: Color = F.c.text,
    valueColor: Color = text,
    ticked: Boolean = false,
    small: Boolean = false,
    minHeight: Dp = 48.dp,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val node = if (small) 18.dp else LineNode
    val rail = if (small) 6.dp else LineRail
    val stroke = if (small) 4.dp else 5.dp
    val side = (LineNode - node) / 2
    var m = modifier.fillMaxWidth().heightIn(min = minHeight)
    if (onClick != null) m = m.clickable(onClickLabel = onClickLabel, onClick = onClick)
    Row(
        m.drawBehind {
            val c = Offset(LineCentre.toPx(), size.height / 2)
            if (above != null) drawLine(above, Offset(c.x, -0.5f), c, rail.toPx())
            if (below != null) drawLine(below, c, Offset(c.x, size.height + 0.5f), rail.toPx())
            if (ticked) drawCircle(mark, node.toPx() / 2, c)
            else {
                drawCircle(hole, node.toPx() / 2 - 1, c)
                drawCircle(mark, (node - stroke).toPx() / 2, c, style = Stroke(stroke.toPx()))
            }
        }.padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(horizontal = side).size(node), contentAlignment = Alignment.Center) {
            if (ticked) Icon(Ic.check, null, tint = hole, modifier = Modifier.size(node * 0.72f))
        }
        Spacer(Modifier.width(LineGap))
        NameValue(
            Modifier.weight(1f), name = { Text(name, style = T.body(15.sp, FontWeight.SemiBold).copy(color = text)) },
            value = { if (value != null) NumText(value, style = T.number(15.sp).copy(color = valueColor)) },
        )
    }
}

/** A session ready to start or going on, over the whole width: a block of its line's colour. */
@Composable
fun Slab(paint: LinePaint, modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.bleed().fillMaxWidth().background(paint.fill).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(gap), content = content,
    )
}

/** The head of a session: badge, name, minutes. [letter] null: a run. */
@Composable
fun SlabHead(letter: String?, name: String, minutes: Int?, paint: LinePaint) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LineBadge(letter, paint.ink, paint.fill, 46.dp)
        Spacer(Modifier.width(14.dp))
        FitTitle(name, T.title(32.sp).copy(color = paint.ink, lineHeight = 34.sp), Modifier.weight(1f).semantics { heading() })
        if (minutes != null) {
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("$minutes", style = T.number(32.sp).copy(color = paint.ink))
                Text("мин", style = T.body(13.sp, FontWeight.SemiBold).copy(color = paint.ink))
            }
        }
    }
}

/** A button on a line: of its ink, or a shade of the line when it is not the main one ([quiet]). */
@Composable
fun LineButton(
    text: String, onClick: () -> Unit, paint: LinePaint, modifier: Modifier = Modifier,
    quiet: Boolean = false, height: Dp = 56.dp, enabled: Boolean = true,
) {
    Box(
        modifier.heightIn(min = height).clip(RoundedCornerShape(F.shape.radiusSmall)).background(if (quiet) paint.shade else paint.ink)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, textAlign = TextAlign.Center, maxLines = 2,
            style = T.body(if (quiet) 16.sp else 18.sp, FontWeight.Bold).copy(color = if (quiet) paint.ink else paint.onInk, lineHeight = 21.sp),
        )
    }
}

/** What is under a line of words on the coloured ground, a tap away («Как бежать»). */
@Composable
fun LineFold(title: String, paint: LinePaint, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.heightIn(min = 44.dp).clickable(onClickLabel = if (open) "Скрыть" else "Показать") { open = !open },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = T.body(15.sp, FontWeight.SemiBold).copy(color = paint.ink))
            Icon(Ic.chevron, null, tint = paint.ink, modifier = Modifier.size(14.dp).rotate(if (open) -90f else 90f))
        }
        if (open) content()
    }
}

/**
 * What is open on the line now: the stop's card, over the whole width, with the line running into it ([above]) and out of
 * it ([below]). [whole]: over all the height it is given.
 */
@Composable
fun LineCard(paint: LinePaint, above: Color?, below: Color?, modifier: Modifier = Modifier, whole: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth().onLine(above, below).padding(vertical = 8.dp)) {
        Column((if (whole) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).clip(RoundedCornerShape(F.shape.radius)).background(paint.fill).padding(16.dp), content = content)
    }
}

/** A few short answers in one row on a card, the picked one in the card's ink. */
@Composable
fun LinePicks(options: List<String>, selected: Int?, paint: LinePaint, height: Dp = 46.dp, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, text ->
            val on = selected == i
            Box(
                Modifier.weight(1f).height(height).clip(RoundedCornerShape(F.shape.radiusSmall)).background(if (on) paint.ink else paint.shade)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(i) },
                contentAlignment = Alignment.Center,
            ) { Text(text, style = T.number(17.sp).copy(color = if (on) paint.onInk else paint.ink), maxLines = 1) }
        }
    }
}

/** A session ahead in one row of its colour: the day, the badge, the name, the minutes. */
@Composable
fun DepartureRow(day: String?, letter: String?, name: String, minutes: Int?, paint: LinePaint, onClick: () -> Unit) {
    Row(
        Modifier.bleed().fillMaxWidth().heightIn(min = 52.dp).background(paint.fill)
            .clickable(onClickLabel = "Подробнее о дне", onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(46.dp)) { if (day != null) Text(day, style = T.body(15.sp, FontWeight.Bold).copy(color = paint.ink), maxLines = 1) }
        LineBadge(letter, paint.ink, paint.fill)
        Spacer(Modifier.width(14.dp))
        Text(name, style = T.body(18.sp, FontWeight.Bold).copy(color = paint.ink, lineHeight = 22.sp), modifier = Modifier.weight(1f))
        if (minutes != null) {
            Spacer(Modifier.width(10.dp))
            Text("$minutes", style = T.number(24.sp).copy(color = paint.ink))
        }
    }
}

/** One of a few answers in a row, a plain block; the picked one is light. */
@Composable
fun Choice(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(F.shape.radiusSmall)).background(if (selected) F.c.text else F.c.surface2)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text, style = T.body(15.sp, FontWeight.SemiBold).copy(color = if (selected) F.c.bg else F.c.text), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
        )
    }
}
