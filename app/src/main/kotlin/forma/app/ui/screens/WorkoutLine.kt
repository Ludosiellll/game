package forma.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.LiftItem
import forma.app.data.SetEntity
import forma.app.ui.Texts
import forma.app.ui.components.Hairline
import forma.app.ui.components.LineButton
import forma.app.ui.components.LineCard
import forma.app.ui.components.LinePicks
import forma.app.ui.components.NameValue
import forma.app.ui.components.NumText
import forma.app.ui.components.Stop
import forma.app.ui.components.onLine
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.LinePaint
import forma.app.ui.theme.T
import forma.core.model.Cues
import forma.core.model.Exercise
import forma.core.strength.Plates
import forma.core.text.Ru

/** A plain dark card's paint: the rest between the sets, nothing to press in the line's own colour but the way on. */
val darkCard: LinePaint @Composable get() = LinePaint(F.c.surface2, F.c.text, F.c.bg, lerp(F.c.surface2, F.c.text, 0.13f))

/** «0» … «5+»: how many more reps were left. Tapped again, the answer is taken back. */
@Composable
fun ReservePicks(value: Int?, paint: LinePaint, onChange: (Int?) -> Unit) =
    LinePicks(List(6) { if (it == 5) "5+" else "$it" }, value, paint) { onChange(if (value == it) null else it) }

/** A fact of the card in one row: what it is and its figure; a tap where there is something to open. */
@Composable
fun CardRow(name: String, value: String?, paint: LinePaint, onClickLabel: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.heightIn(min = 44.dp).clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier.heightIn(min = 26.dp)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NameValue(
            Modifier.weight(1f), name = { Text(name, style = T.body(15.sp, FontWeight.Medium).copy(color = paint.soft)) },
            value = { if (value != null) NumText(value, style = T.number(15.sp).copy(color = paint.ink)) },
        )
        if (onClick != null) Icon(Ic.chevron, null, tint = paint.soft, modifier = Modifier.size(14.dp))
    }
}

/** The plates on each side of the bar for [total]: «На сторону», «20 + 15 кг». */
@Composable
fun PlatesRow(total: Double, bar: Double, paint: LinePaint) {
    val l = Plates.loadout(total, bar)
    CardRow("На сторону", (if (l.isExact(total)) "" else "≈\u00A0") + if (l.perSide.isEmpty()) "только гриф" else l.perSide.joinToString(" + ") { Ru.kg(it) } + "\u00A0кг", paint)
}

/**
 * The warm-up as small stops before the card: each is ticked with a tap, all of them by the first, or all skipped; when nothing of it is left it
 * folds into one stop, and a tap on it brings the sets back.
 */
@Composable
fun WarmUpStops(
    item: LiftItem, ex: Exercise, marks: Set<Int>, skipped: Boolean, paint: LinePaint, above: Color?,
    onTick: (Int) -> Unit, onAll: () -> Unit, onSkip: () -> Unit, onBack: () -> Unit,
) {
    val left = item.warmups.indices.any { it !in marks } && !skipped
    if (!left) {
        Stop(
            if (skipped) "Разминка пропущена" else "Разминка сделана", null, mark = paint.fill, hole = if (skipped) F.c.bg else paint.ink, above = above, below = paint.fill,
            text = F.c.text2, ticked = !skipped, small = true, minHeight = 44.dp, onClick = onBack, onClickLabel = "Вернуть разминку",
        )
        return
    }
    // The line behind the whole row: with a large font «Пропустить» makes it taller than the stop.
    Row(Modifier.onLine(above, paint.fill), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Stop(
                "Разминка", null, mark = paint.fill, hole = F.c.bg, above = above, below = paint.fill, small = true, minHeight = 44.dp,
                onClick = onAll, onClickLabel = "Отметить всю разминку",
            )
        }
        Text(
            "Пропустить", style = T.body(15.sp, FontWeight.Medium).copy(color = F.c.text2),
            modifier = Modifier.clickable(onClickLabel = "Пропустить разминку", onClick = onSkip).padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
        )
    }
    item.warmups.forEachIndexed { i, s ->
        val done = i in marks
        Stop(
            Texts.weightReps(ex, s.weight, s.reps), null, mark = paint.fill, hole = if (done) paint.ink else F.c.bg, above = paint.fill, below = paint.fill,
            modifier = Modifier.testTag("warm-up"), text = if (done) F.c.text2 else F.c.text, ticked = done, small = true, minHeight = 44.dp,
            onClick = { onTick(i) }, onClickLabel = if (done) "Снять отметку" else "Отметить разминочный подход",
        )
    }
}

/**
 * The rest, in the place of the set's card: the time left the largest thing in the gym, what comes next under it.
 * [leftMs] is read here alone, five times a second. [unrated]: the set just done has no reserve marked — asked here,
 * where the eyes are after «Подход сделан», and answered with one tap.
 */
@Composable
fun RestCard(
    leftMs: () -> Long, totalMs: Long, name: String, set: String, load: String, paint: LinePaint, above: Color?, below: Color?, modifier: Modifier = Modifier,
    advice: String?, plates: (@Composable () -> Unit)?, unrated: Boolean, onRate: (Int) -> Unit,
    onUndo: (() -> Unit)?, onShowSet: () -> Unit, onMore: () -> Unit, onSkip: () -> Unit, ask: (@Composable () -> Unit)?,
) {
    val dark = darkCard
    LineCard(dark, above, below, modifier) {
        NameValue(
            Modifier.heightIn(min = 44.dp), name = { Text("Отдых", style = T.title(26.sp)) },
            value = {
                if (onUndo != null) Text(
                    "Отменить подход", style = T.body(15.sp, FontWeight.Medium).copy(color = F.c.text2),
                    modifier = Modifier.clickable(onClick = onUndo).padding(vertical = 12.dp),
                )
            },
        )
        RestClock(leftMs, totalMs, paint)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Показать подход", onClick = onShowSet),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NameValue(
                Modifier.weight(1f),
                name = {
                    Column {
                        Text(name, style = T.body(17.sp, FontWeight.Bold))
                        Text(set, style = T.secondary(15.sp))
                    }
                },
                value = { NumText(load, style = T.number(17.sp)) },
            )
            Icon(Ic.chevron, null, tint = F.c.text2, modifier = Modifier.size(14.dp))
        }
        plates?.invoke()
        if (advice != null) Text(Ru.glue(advice), style = T.body(16.sp))
        if (unrated) RateLast(dark, onRate)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LineButton("+30 секунд", onMore, dark, Modifier.weight(1f), quiet = true, height = 58.dp)
            LineButton("К подходу", onSkip, LinePaint(dark.fill, paint.fill, paint.ink), Modifier.weight(1f), height = 58.dp)
        }
    }
    // Asked once, under the card: it must not push the time and the buttons out of a small screen.
    if (ask != null) Box(Modifier.fillMaxWidth().onLine(below, below).padding(start = 38.dp)) { ask() }
}

/** How many reps were left in the set just done. */
@Composable
fun RateLast(paint: LinePaint, onRate: (Int) -> Unit) {
    Column(Modifier.testTag("rate-last").padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Сколько ещё оставалось?", style = T.body(15.sp, FontWeight.SemiBold).copy(color = paint.ink))
        ReservePicks(null, paint) { if (it != null) onRate(it) }
    }
}

@Composable
private fun RestClock(leftMs: () -> Long, totalMs: Long, paint: LinePaint) {
    val left = leftMs().coerceAtLeast(0)
    BasicText(
        Ru.clock(((left + 999) / 1000).toInt()), style = T.number(116.sp).copy(color = F.c.text, lineHeight = 116.sp), maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 48.sp, maxFontSize = 116.sp, stepSize = 2.sp),
    )
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(lerp(F.c.surface2, F.c.text, 0.13f))) {
        Box(Modifier.fillMaxWidth((left.toFloat() / totalMs.coerceAtLeast(1)).coerceIn(0f, 1f)).height(8.dp).background(paint.fill))
    }
}

/** How the exercise is done, what works and why it stands here. */
@Composable
fun HowDialog(item: LiftItem, ex: Exercise, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text(item.name, style = T.title(20.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Cues.of(item.exerciseId)?.let { Text(it, style = T.body(16.sp)) }
                Text(Texts.muscles(ex), style = T.secondary(15.sp))
                Text(Texts.roleLine(item.slot.role, ex) + " " + Texts.orderWhy(item.slot.role, ex), style = T.secondary(15.sp))
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Понятно", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) } },
    )
}

/** The reserve of the last set of an exercise already left behind, one tap to answer. */
@Composable
fun RateDialog(name: String, set: String, onDismiss: () -> Unit, onRate: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text(name, style = T.title(20.sp)) },
        text = {
            Column {
                NumText(set, style = T.number(18.sp))
                RateLast(darkCard, onRate)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Закрыть", style = T.body(15.sp)) } },
    )
}

/** The sets done of one exercise, each a tap from being put right. */
@Composable
fun SetsDialog(name: String, ex: Exercise, sets: List<SetEntity>, onDismiss: () -> Unit, onPick: (SetEntity) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text(name, style = T.title(20.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                sets.forEachIndexed { i, s ->
                    if (i > 0) Hairline()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = "Исправить подход") { onPick(s) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NumText("${i + 1}", style = T.number(16.sp).copy(color = F.c.text2), modifier = Modifier.width(28.dp))
                        NumText(Texts.weightReps(ex, s.weight, s.reps), style = T.number(18.sp), modifier = Modifier.weight(1f))
                        if (s.rir != null) Text("ещё ${if (s.rir >= 5) "5+" else s.rir}", style = T.secondary(15.sp), modifier = Modifier.padding(end = 10.dp))
                        Icon(Ic.chevron, null, tint = F.c.text2, modifier = Modifier.size(14.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Закрыть", style = T.body(15.sp)) } },
    )
}
