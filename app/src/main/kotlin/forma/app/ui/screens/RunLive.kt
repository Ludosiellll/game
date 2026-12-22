package forma.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import forma.app.run.CoachText
import forma.app.run.RunService
import forma.app.run.RunSession
import forma.app.run.RunUi
import forma.app.ui.LocalNav
import forma.app.ui.LocalSettings
import forma.app.ui.Screen
import forma.app.ui.components.LineCard
import forma.app.ui.components.PrimaryButton
import forma.app.ui.components.RoundIcon
import forma.app.ui.components.Stop
import forma.app.ui.components.TopBar
import forma.app.ui.components.railAhead
import forma.app.ui.components.ringAhead
import forma.app.ui.components.runLine
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.LinePaint
import forma.app.ui.theme.T
import forma.core.run.Lap
import forma.core.run.RunTimeline
import forma.core.run.RunTracker
import forma.core.run.RunType
import forma.core.run.RunWorkout
import forma.core.run.Segment
import forma.core.run.SegmentKind
import forma.core.run.Track
import forma.core.text.Ru
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The parts of the run that count as its reps: the stretches of running in a run/walk, else the work. */
private fun RunWorkout.reps(): List<IndexedValue<Segment>> =
    segments.withIndex().filter { it.value.kind == if (type == RunType.RUN_WALK) SegmentKind.RUN else SegmentKind.WORK }

/** «Отрезок 4», «Отрезки 4 и 5», «Отрезки 4–6»: the reps from [a] to [b]. */
private fun RunWorkout.repWords(a: Int, b: Int): String {
    val one = if (type == RunType.RUN_WALK) "Бег" else "Отрезок"
    val many = if (type == RunType.RUN_WALK) "Бег" else "Отрезки"
    return when (b) { a -> "$one $a"; a + 1 -> "$many $a и $b"; else -> "$many $a–$b" }
}

private fun sizeOf(s: Segment): String = s.laps?.let { Ru.laps(it) } ?: if (s.seconds % 60 == 0) "${s.seconds / 60}\u00A0мин" else Ru.clock(s.seconds)

/** What to hold in [s]: «по 44–46 с» a lap on a stadium, the pace on the road; null where there is none. */
private fun holdOf(s: Segment, lapM: Int?): String? {
    val p = s.pace ?: return null
    return if (lapM != null) "круг ${Ru.lapRange(Track.lapSec(p.fast.toDouble(), lapM), Track.lapSec(p.slow.toDouble(), lapM))}"
    else "${Ru.pace(p.fast.toDouble())}–${Ru.pace(p.slow.toDouble())}"
}

/**
 * The parts behind the one at [index]: the warm-up, then the reps with the times of the last three as pressed
 * («Отрезки 1–3», «43, 44, 44 с»). Laps come in [laps], the last eight.
 */
internal fun runBehind(w: RunWorkout, index: Int, laps: List<Lap>): List<Pair<String, String?>> {
    val out = mutableListOf<Pair<String, String?>>()
    w.segments.withIndex().firstOrNull { it.value.kind == SegmentKind.WARMUP && it.index < index }?.let { out += CoachText.segmentName(w, it.index) to sizeOf(it.value) }
    val done = w.reps().count { it.index < index }
    if (done > 0) {
        val times = laps.filter { it.rep != null }.groupBy { it.rep!! }.toSortedMap().values
            .filter { it.first().number == 1 && it.last().closesRep }.map { ls -> ls.sumOf { it.seconds } }.takeLast(3)
        val said = when {
            times.isEmpty() -> "из ${w.reps().size}"
            times.all { it < 59.5 } -> times.joinToString(", ") { "${it.roundToInt()}" } + "\u00A0с"
            else -> times.joinToString(", ") { Ru.clock(it.roundToInt()) }
        }
        out += w.repWords(1, done) to said
    }
    return out
}

/** The parts after the one at [index]: the next with its size, the reps left, the cool-down. */
internal fun runAhead(w: RunWorkout, index: Int): List<Pair<String, String?>> {
    val out = mutableListOf<Pair<String, String?>>()
    val next = w.segments.getOrNull(index + 1) ?: return out
    out += CoachText.segmentName(w, index + 1) to (holdOf(next, w.lapMeters) ?: sizeOf(next))
    val reps = w.reps()
    val left = reps.withIndex().filter { it.value.index > index + 1 }
    if (left.isNotEmpty()) out += w.repWords(left.first().index + 1, reps.size) to (holdOf(left.first().value.value, w.lapMeters) ?: sizeOf(left.first().value.value))
    w.segments.withIndex().lastOrNull { it.value.kind == SegmentKind.COOLDOWN && it.index > index + 1 }?.let { out += CoachText.segmentName(w, it.index) to sizeOf(it.value) }
    return out
}

/** A lap against its target in words: «в темпе», «быстрее на 1 с». Colours alone were lost in the sun. */
internal fun lapSaid(l: Lap): String {
    val off = when {
        l.slow != null && l.seconds > l.slow!! -> l.seconds - l.slow!!
        l.fast != null && l.seconds < l.fast!! -> l.seconds - l.fast!!
        else -> 0.0
    }
    val r = (abs(off) * 10).roundToInt() / 10.0
    return when {
        l.verdict == null -> ""
        r < 0.1 || l.verdict == 0 -> "в темпе"
        else -> (if (off > 0) "медленнее на " else "быстрее на ") + Ru.one(r).removeSuffix(",0") + "\u00A0с"
    }
}

/**
 * The run going on, as one line (Denis picked «Маршрут», 22 December): the parts behind with their times, the one now
 * open in red with its clock, the parts ahead under it. Nothing scrolls, and the card stands on the parts ahead, so
 * «Круг» is in one place from the start to the finish.
 */
@Composable
fun RunActiveScreen() {
    val nav = LocalNav.current
    val context = LocalContext.current
    val ui by RunSession.ui.collectAsState()
    val settings = LocalSettings.current
    // Kept through a turn of the phone: a run in the pocket must not come back unlocked.
    var locked by rememberSaveable { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    // Over the lock screen while the run screen is open: the clock and "lap" without unlocking.
    DisposableEffect(Unit) {
        val activity = context as? forma.app.MainActivity
        activity?.showOverLock(true)
        onDispose { activity?.showOverLock(false) }
    }
    val u = ui
    // The run was on this screen and is gone (cleared from elsewhere: the cloud replaced the data): back, as before.
    val had = remember { booleanArrayOf(false) }
    if (u != null) had[0] = true
    if (u == null && had[0]) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    if (u == null) {
        val error by RunSession.startError.collectAsState()
        var late by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(1500); late = true }
        // Not started: said, not a silent step back to the screen before.
        if (error != null || late) {
            ScrollScreen(bottomInset = true) {
                TopBar("Пробежка", onBack = { RunSession.clearStartError(); nav.back() })
                Text(error ?: "Пробежка не запустилась. Попробуй ещё раз.", style = T.body(16.sp))
                PrimaryButton("Назад", { RunSession.clearStartError(); nav.back() }, Modifier.fillMaxWidth())
            }
        }
        return
    }
    val w = u.workout
    val finished = u.state == RunTracker.State.FINISHED
    LaunchedEffect(finished) { if (finished) nav.replaceTop(Screen.RunDone(0)) }

    val line = runLine()
    val rail = railAhead
    // Waiting on the line, the part shown is the rep about to start: the warm-up is behind.
    val at = if (u.waiting) u.timeline.index + 1 else u.timeline.index
    val over = w.continuable && u.timeline.finished
    val behind = if (w.isOpenEnded) emptyList() else runBehind(w, if (over) w.segments.size else at, u.recentLaps)
    val ahead = if (w.isOpenEnded || over) emptyList() else runAhead(w, at)
    val fs = LocalDensity.current.fontScale
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 4.dp)) {
        RunHead(u, locked) { locked = !locked }
        BoxWithConstraints(Modifier.weight(1f)) {
            // The parts beside the card take what its clock and buttons leave: the next one first.
            val need = CardWords * fs + CardRest
            // Not even a small clock fits (a small phone with the largest font): the words scroll, the buttons stay.
            val tight = maxHeight < need - 76.dp
            val slots = ((maxHeight - need) / StopHeight).toInt().coerceAtLeast(0)
            val under = minOf((slots + 1) / 2, 3, runAheadMost(w))
            val above = minOf(slots - under, 2).coerceAtLeast(0)
            Column(Modifier.fillMaxSize()) {
                val shown = behind.takeLast(above)
                shown.forEachIndexed { i, (name, value) ->
                    Stop(
                        name, value, mark = line.fill, hole = line.ink, above = line.fill.takeIf { i > 0 || behind.size > shown.size }, below = line.fill,
                        ticked = true, minHeight = StopHeight,
                    )
                }
                LineCard(line, line.fill.takeIf { behind.isNotEmpty() }, rail.takeIf { ahead.isNotEmpty() }, Modifier.weight(1f), whole = true) {
                    Column(Modifier.weight(1f).then(if (tight) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                        PartNow(u, at, over, line, fills = !tight)
                    }
                    Buttons(u, locked, line)
                }
                // No room for a stop (a small phone): the next part in words at least.
                if (under == 0 && runAheadMost(w) > 0) Text(
                    ahead.firstOrNull()?.let { (name, value) -> "Дальше: " + listOfNotNull(name, value).joinToString(", ") }.orEmpty(),
                    style = T.secondary(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
                )
                Column(Modifier.height(StopHeight * under)) {
                    ahead.take(under).forEachIndexed { i, (name, value) ->
                        Stop(
                            name, value, mark = ringAhead, hole = F.c.bg, above = rail, below = rail.takeIf { i < ahead.lastIndex },
                            text = F.c.text2, minHeight = StopHeight,
                        )
                    }
                }
            }
        }
    }
}

private val StopHeight = 46.dp

/** What the card needs at its fullest: the words, which grow with the font, and the clock, buttons and gaps, which do not. */
private val CardWords = 190.dp
private val CardRest = 340.dp

/** The most parts [runAhead] ever lists for [w]: the room under the card stays the same for the whole run. */
private fun runAheadMost(w: RunWorkout): Int = if (w.isOpenEnded) 0 else w.segments.indices.maxOfOrNull { runAhead(w, it).size } ?: 0

/** The name of the run, how long and how far it has gone, the lock; what is wrong with GPS, when something is. */
@Composable
private fun RunHead(u: RunUi, locked: Boolean, onLock: () -> Unit) {
    val w = u.workout
    val lapM = w.lapMeters
    val far = when {
        // On a stadium by the laps pressed, GPS on or off: that is how far it is there.
        lapM != null && u.laps > 0 -> "${u.laps}\u00A0${Ru.plural(u.laps, "круг", "круга", "кругов")}"
        lapM != null && !u.gps -> null
        // Without GPS the steps may give the distance (the stride learnt on earlier runs): roughly, said so.
        !u.gps && u.distanceM > 0 -> "${Ru.km2(u.distanceM)}\u00A0км по шагам"
        u.gps -> "${Ru.km2(u.distanceM)}\u00A0км"
        else -> null
    }
    // How long the whole run is; not of a race, which lasts as long as it is run.
    val whole = if (u.timeline.finished || w.testMeters != null) "" else " из ${Ru.clock(w.totalSeconds)}"
    val passed = listOfNotNull((Ru.clock(u.elapsedSec) + whole).takeIf { !w.isOpenEnded }, far).joinToString(" · ")
    val acc = u.gpsAccuracy
    val signal = when {
        !u.gps && lapM == null -> "Без GPS"
        !u.gps -> null
        // Fixes stopped (a bridge, tall buildings): not the last accuracy.
        u.gpsLost -> "GPS: нет сигнала"
        acc == null -> "GPS: ищем спутники"
        acc > 15 -> "GPS: слабый сигнал, ${acc.roundToInt()}\u00A0м"
        else -> null
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        Column(Modifier.weight(1f)) {
            BasicText(
                if (w.isOpenEnded) "Свободный бег" else runName(w), style = T.title(22.sp), maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 22.sp, stepSize = 0.5.sp),
            )
            if (passed.isNotEmpty()) Text(passed, style = T.secondary(15.sp))
            if (signal != null) Text(signal, style = T.secondary(15.sp))
        }
        RoundIcon(
            Ic.lock, if (locked) "Разблокировать экран" else "Заблокировать экран", onLock, size = 46.dp,
            fill = if (locked) F.c.text else null, tint = if (locked) F.c.bg else F.c.text,
        )
    }
}

/** The part being run: its name, what to hold, the clock, and under it the laps or the pace. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.PartNow(u: RunUi, at: Int, over: Boolean, line: LinePaint, fills: Boolean) {
    val w = u.workout
    val tl = u.timeline
    val lapM = w.lapMeters
    val seg = w.segments.getOrNull(at).takeIf { !over }
    // A free run's own target, if the runner set one.
    val target = seg?.pace ?: w.targetPace?.takeIf { w.isOpenEnded }
    // A time trial shows the race clock: the finish is the last lap press, not a planned time.
    val race = w.testMeters != null && seg?.kind == SegmentKind.WORK && !u.waiting
    val repNo = if (seg?.kind == SegmentKind.WORK) w.segments.take(at + 1).count { it.kind == SegmentKind.WORK } else null
    val lapsInRep = seg?.laps?.let { ceil(it).toInt() }
    val last = u.lastLap
    // A rep measured in laps: the lap being run, against its target. A part measured in time: how much of it is left.
    val byLap = lapM != null && repNo != null && lapsInRep != null && !race && !u.waiting && u.lapClock != null
    fun lap(p: forma.core.run.PaceRange) = Ru.lapRange(Track.lapSec(p.fast.toDouble(), lapM!!), Track.lapSec(p.slow.toDouble(), lapM))

    val lapNow = if (repNo != null && last?.rep == repNo && !last.closesRep) last.number + 1 else 1
    val stride = if (u.waiting) null else RunTimeline.stride(w, tl.totalElapsed)
    val name = when {
        w.isOpenEnded -> null
        over -> "План выполнен"
        seg != null -> CoachText.segmentName(w, at)
        else -> "Готово"
    }
    val hold = when {
        u.restored && u.state == RunTracker.State.PAUSED ->
            "Телефон закрыл приложение во время пробежки. Время и дистанция до этого сохранены."
        // The warm-up's strides: which one and how long to go, or how long until the next.
        stride != null -> when {
            stride.on -> "Ускорение ${stride.n} из ${stride.of}, ещё ${stride.left}\u00A0с. Не в полную силу."
            stride.n == 1 -> "Через ${stride.left}\u00A0с ускорения: ${stride.of} по ${RunTimeline.STRIDE_SEC}\u00A0с, между ними трусца."
            else -> "Трусца. Ускорение ${stride.n} из ${stride.of} через ${stride.left}\u00A0с."
        }
        u.waiting -> CoachText.startWhere(w, at) + "."
        // A race: the lap to hold, and on the last one, run on what is left, how it ends. On the road nothing is pressed.
        race && lapM != null && (target == null || lapNow >= (lapsInRep ?: 1)) -> "На финише нажми «Круг»."
        over -> "Закончи, когда хватит."
        target == null -> null
        lapM == null -> if (seg?.kind == SegmentKind.WORK || w.isOpenEnded) "Темп ${Ru.pace(target.fast.toDouble())}–${Ru.pace(target.slow.toDouble())}\u00A0мин/\u2060км" else "Не быстрее ${Ru.pace(target.fast.toDouble())}\u00A0мин/\u2060км"
        seg?.kind == SegmentKind.WORK || w.isOpenEnded -> "Круг за ${lap(target)}"
        else -> "Круг не быстрее ${Ru.lap(Track.lapSec(target.fast.toDouble(), lapM))}"
    }
    if (name != null) Text(name, style = T.title(26.sp).copy(color = line.ink, lineHeight = 31.sp))
    if (hold != null) Text(Ru.glue(hold), style = T.body(18.sp, FontWeight.SemiBold).copy(color = line.ink), modifier = Modifier.padding(top = 4.dp))

    // On the line, the lap to run is the largest thing on the screen (23 November: «На старт» was, and the lap a small tile).
    val clock = when {
        u.waiting -> seg?.pace?.takeIf { lapM != null }?.let { lap(it).removeSuffix(" с") } ?: "Старт"
        w.isOpenEnded || over -> Ru.clock(u.elapsedSec)
        race -> Ru.clock(tl.segmentElapsed)
        byLap -> Ru.clock(u.lapClock ?: 0)
        else -> Ru.clock(tl.segmentRemaining)
    }
    // Already huge: a large system font does not make it bigger, it would only push the rest off the screen.
    val size = ((if (fills) 116 else 56) / LocalDensity.current.fontScale).sp
    val under = when {
        u.autoPaused -> "Автопауза. Побежишь, время пойдёт само."
        u.state == RunTracker.State.PAUSED -> "На паузе"
        u.waiting -> if (seg?.pace != null && lapM != null) (if (clock.contains(':')) "за круг" else "секунд за круг") else null
        over -> "Сверх плана ${Ru.clock(u.overSec)}"
        w.isOpenEnded -> null
        race || byLap -> if (lapM != null && lapsInRep != null && lapsInRep > 1) "Круг ${minOf(lapNow, lapsInRep)} из $lapsInRep" else null
        else -> "осталось"
    }
    Column(if (fills) Modifier.weight(1f) else Modifier, verticalArrangement = Arrangement.Center) {
        BasicText(
            clock, Modifier.fillMaxWidth().then(if (fills) Modifier.weight(1f, fill = false) else Modifier),
            style = T.number(size).copy(color = line.ink, lineHeight = 1.em), maxLines = 1,
            // "25:04" or "1:05:09" must fit a narrow phone, and a short one: the timer shrinks instead of being cut.
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = size, stepSize = 2.sp),
        )
        if (under != null) Text(under, style = T.body(16.sp, FontWeight.SemiBold).copy(color = line.ink))
    }

    Row(Modifier.padding(top = 8.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (lapM != null) {
            // In a rest: the next rep's lap, the one to get ready for. Else the lap being run, where it is not the clock above.
            val next = if (seg?.kind == SegmentKind.RECOVERY) w.segments.drop(at + 1).firstOrNull { it.kind == SegmentKind.WORK }?.pace else null
            val also = next != null || (!byLap && !u.waiting && last != null)
            when {
                next != null -> Figure("Следующий", lap(next), "за круг", line, Modifier.weight(1f))
                // Before the first press it is the time since the start, which the clock above says.
                !byLap && !u.waiting && last != null && u.lapClock != null -> Figure("Этот круг", Ru.clock(u.lapClock!!), null, line, Modifier.weight(1f))
            }
            if (last != null) Figure(if (also) "Прошлый" else "Прошлый круг", (if (last.rough) "≈" else "") + Ru.lap(last.seconds), lapSaid(last), line, Modifier.weight(1f))
        } else if (u.gps) {
            val pace = u.pace
            val inRange = pace != null && target != null && pace >= target.fast - 3 && pace <= target.slow + 3
            Figure("Сейчас", pace?.let { Ru.pace(it) } ?: "–:––", when {
                pace == null || target == null -> "мин/км"
                inRange -> "в темпе"
                pace < target.fast -> "быстрее цели"
                // Slower than an easy pace is fine.
                seg?.kind == SegmentKind.WORK || w.isOpenEnded -> "медленнее цели"
                else -> "мин/км"
            }, line, Modifier.weight(1f))
            Figure("В среднем", u.avgPace?.let { Ru.pace(it) } ?: "–:––", "мин/км", line, Modifier.weight(1f))
        }
    }
}

/** A figure to catch at a run: what it is, the number, a word on it. */
@Composable
private fun Figure(name: String, value: String, word: String?, line: LinePaint, modifier: Modifier) {
    Column(modifier) {
        Text(name, style = T.body(15.sp).copy(color = line.soft), maxLines = 1)
        BasicText(value, style = T.number(28.sp).copy(color = line.ink), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = 28.sp, stepSize = 1.sp))
        if (!word.isNullOrEmpty()) Text(word, style = T.body(15.sp, FontWeight.SemiBold).copy(color = line.ink))
    }
}

/**
 * The buttons of the card. The large one is «Круг» on a stadium (the lock leaves it alone: it is what the runner needs on
 * the line), «Пауза» on the road, «Продолжить» while paused. The others are held, everywhere: the phone is in the hand,
 * and a stray tap threw away the warm-up, or in the cool-down ended the run with no way back.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Buttons(u: RunUi, locked: Boolean, line: LinePaint) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val w = u.workout
    val paused = u.state == RunTracker.State.PAUSED
    val lap = w.lapMeters != null && !paused
    fun send(action: String) = RunService.send(context, action)
    val shape = RoundedCornerShape(F.shape.radiusSmall)
    val on = lap || !locked
    val word = if (paused) "Продолжить" else if (lap && u.waiting) "Старт" else if (lap) "Круг" else "Пауза"
    Box(
        Modifier.fillMaxWidth().height(112.dp).clip(shape).background(if (on) line.ink else line.shade)
            .semantics { contentDescription = word }
            .combinedClickable(enabled = on, role = Role.Button, onClickLabel = if (lap) "Отметить круг на линии" else null, onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                send(if (paused) RunService.ACTION_RESUME else if (lap) RunService.ACTION_LAP else RunService.ACTION_PAUSE)
            }),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            word,
            style = T.title((if (paused) 28 else 34).sp).copy(color = if (on) line.onInk else line.soft),
        )
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun held(text: String, label: String, action: String) = Box(
            Modifier.weight(1f).height(50.dp).clip(shape).background(line.shade).semantics { contentDescription = text }
                .combinedClickable(
                    enabled = !locked, role = Role.Button, onClickLabel = "Удерживай: ${label.lowercase()}", onClick = {},
                    onLongClickLabel = label, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); send(action) },
                ).padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text, style = T.body(16.sp, FontWeight.Bold).copy(color = if (locked) line.soft.copy(alpha = 0.6f) else line.ink, textAlign = TextAlign.Center), maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 16.sp, stepSize = 0.5.sp),
            )
        }
        if (lap) held("Пауза", "Поставить на паузу", RunService.ACTION_PAUSE)
        if (w.segments.size > 1 && u.timeline.segment != null) held("Пропуск", "Пропустить эту часть", RunService.ACTION_SKIP)
        held("Стоп", "Закончить пробежку", RunService.ACTION_STOP)
    }
    Text(
        if (!locked) "Удерживай, чтобы сработало" else if (w.lapMeters != null) "Заблокировано всё, кроме «Круг»" else "Экран заблокирован",
        style = T.body(14.sp).copy(color = line.soft, textAlign = TextAlign.Center), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
