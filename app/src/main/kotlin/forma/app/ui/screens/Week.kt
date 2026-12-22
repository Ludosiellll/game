package forma.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.DayItem
import forma.app.data.Kind
import forma.app.data.MovedRun
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.components.Hairline
import forma.app.ui.components.LineBadge
import forma.app.ui.components.gymLine
import forma.app.ui.components.lineLetter
import forma.app.ui.components.lineName
import forma.app.ui.components.ringAhead
import forma.app.ui.components.runLine
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.core.plan.DaySwap
import forma.core.plan.PlannedSession
import forma.core.plan.Program
import forma.core.plan.SessionKind
import forma.core.run.RunType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * A session in the week: as long as it takes. [templateId] null: a run. [on]: of its line's colour, being ahead or done
 * ([ticked]); else an outline — missed, moved or done on another day, which [words] say.
 */
private data class Capsule(val title: String, val templateId: String?, val words: String, val minutes: Int, val on: Boolean = true, val ticked: Boolean = false) {
    val run get() = templateId == null
}

/** The shortest day the scale of the week is made for: a week of short runs is not drawn as one of long days. */
private const val LONG_DAY = 75

/**
 * The week, a row a day (Denis picked «Маршрут», 22 December): the date and its sessions as capsules of their lines'
 * colours, as long as they take. Done has a tick; missed is an outline. A tap opens the day.
 */
@Composable
internal fun WeekRows(p: Program, monday: LocalDate, today: LocalDate, items: List<DayItem>, trialOn: LocalDate?, swaps: List<DaySwap>, moved: MovedRun?) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val days = (0L..6L).map { monday.plusDays(it) }
    val week by produceState<Map<LocalDate, List<Capsule>>>(emptyMap(), p, monday, today, items, trialOn, swaps, moved) {
        // Off the main thread: a plan is worked out for every session.
        value = withContext(Dispatchers.Default) {
            days.associateWith { d ->
                val item = items.firstOrNull { it.date == d }
                val paused = item?.paused == true
                val out = mutableListOf<Capsule>()
                suspend fun run(s: PlannedSession, w: forma.app.data.WorkoutEntity?): forma.core.run.RunWorkout =
                    w?.let { repo.runPlanOf(it.id) } ?: repo.runFor(s.kind, d, trial = d == trialOn)
                // The easy ones, most of the week, by their minutes; another kind by its name.
                fun runWords(w: forma.core.run.RunWorkout) = if (w.type == RunType.EASY || w.type == RunType.RUN_WALK) "${w.totalSeconds / 60}\u00A0мин" else runName(w)
                // The hard run brought here from the day before goes first, as on the day's own screen.
                if (moved != null && !paused && moved.to == d.toEpochDay()) {
                    // By what it is, as any other run of the week.
                    val w = repo.runFor(SessionKind.RUN_QUALITY, d)
                    out += Capsule(runName(w), null, runWords(w), w.totalSeconds / 60)
                }
                val sessions = if (paused) emptyList() else p.on(d, swaps)
                val order = if (sessions.size > 1) repo.dayOrder(d) else null
                (order?.ordered(sessions) ?: sessions).forEach { s ->
                    val done = item?.doneFor(s)
                    val later = item?.doneLaterFor(s)
                    val title = sessionTitle(s, p)
                    fun aside(words: String) = Capsule(title, s.templateId, words, 0, on = false)
                    out += when {
                        // A free run in the place of a planned one is said as it is.
                        done != null && s.isRun && done.templateId == RunType.FREE.name ->
                            Capsule(done.title, null, done.title, (done.durationSec ?: 0) / 60, ticked = true)
                        done != null && s.isRun -> run(s, done).let { Capsule(title, null, runWords(it), it.totalSeconds / 60, ticked = true) }
                        done != null -> Capsule(done.title, done.templateId ?: s.templateId, lineName(done.title), (done.durationSec ?: 0) / 60, ticked = true)
                        // Done on another day of the week: caught up later, or ahead (Saturday's «Низ» on Friday).
                        later != null -> aside("сделано ${onDayShort(LocalDate.ofEpochDay(later.epochDay).dayOfWeek)}")
                        s.kind == SessionKind.RUN_QUALITY && moved?.from == d.toEpochDay() -> aside("перенесено на ${dayShort(LocalDate.ofEpochDay(moved.to).dayOfWeek).lowercase()}")
                        // A day gone by, of the plan as it was then (not a day before the plan was made).
                        d < today && p.createdEpochDay?.let { d.toEpochDay() >= it } != false -> aside("пропущено")
                        s.isRun -> run(s, null).let { Capsule(title, null, runWords(it), it.totalSeconds / 60) }
                        else -> Capsule(title, s.templateId, lineName(title), liftMinutes(repo, p, s, d) ?: 0)
                    }
                }
                // Done beyond the plan of the day: a session caught up, or one extra — on a day off or of a pause too.
                item?.offPlan?.forEach { w ->
                    val lift = w.kind == Kind.LIFT
                    out += Capsule(w.title, if (lift) w.templateId.orEmpty() else null, if (lift) lineName(w.title) else w.title.substringBefore(" · "), (w.durationSec ?: 0) / 60, ticked = true)
                }
                out
            }
        }
    }
    val longest = week.values.maxOfOrNull { l -> l.sumOf { it.minutes } }?.coerceAtLeast(LONG_DAY) ?: LONG_DAY
    Column {
        days.forEach { d ->
            val capsules = week[d]
            val isToday = d == today
            Hairline()
            Row(
                Modifier.testTag("day:$d").fillMaxWidth().heightIn(min = 62.dp).semantics { if (isToday) stateDescription = "Сегодня" }
                    .clickable(onClickLabel = "Подробнее о дне") { nav.push(Screen.Day(d.toEpochDay())) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Today in a filled square, as in a calendar.
                Column(
                    Modifier.widthIn(min = 40.dp).heightIn(min = 44.dp)
                        .then(if (isToday) Modifier.clip(RoundedCornerShape(F.shape.radiusSmall)).background(F.c.text) else Modifier).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(dayShort(d.dayOfWeek), style = T.body(15.sp, FontWeight.Bold).copy(color = if (isToday) F.c.bg else if (capsules.isNullOrEmpty()) F.c.text2 else F.c.text, lineHeight = 18.sp), maxLines = 1)
                    Text("${d.dayOfMonth}", style = T.body(14.sp).copy(color = if (isToday) F.c.bg else F.c.text2, lineHeight = 17.sp), maxLines = 1)
                }
                when {
                    capsules == null -> Unit
                    capsules.isNotEmpty() -> Capsules(p, capsules, longest, Modifier.weight(1f))
                    else -> Text(if (items.firstOrNull { it.date == d }?.paused == true) "Пауза" else "Отдых", style = T.body(15.sp).copy(color = F.c.text2))
                }
            }
        }
        Hairline()
    }
}

/**
 * The capsules of a day side by side, each as wide as its minutes on a scale where the day of [longest] minutes fills the
 * row, and never narrower than its words; one under another where even the words do not fit (a large font).
 */
@Composable
private fun Capsules(p: Program, list: List<Capsule>, longest: Int, modifier: Modifier) {
    val small = 4.dp
    val round = CapsuleHeight / 2
    Layout(
        modifier = modifier,
        content = {
            list.forEachIndexed { i, c ->
                val paint = if (c.run) runLine() else gymLine(p, c.templateId)
                val shape = RoundedCornerShape(
                    topStart = if (i == 0) round else small, bottomStart = if (i == 0) round else small,
                    topEnd = if (i == list.lastIndex) round else small, bottomEnd = if (i == list.lastIndex) round else small,
                )
                val ink = if (c.on) paint.ink else F.c.text2
                Row(
                    Modifier.height(CapsuleHeight).clip(shape).then(if (c.on) Modifier.background(paint.fill) else Modifier.border(2.dp, ringAhead, shape)).padding(start = 9.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    LineBadge(if (c.run) null else lineLetter(c.title), if (c.on) paint.ink else ringAhead, if (c.on) paint.fill else F.c.bg, 26.dp)
                    BasicText(
                        c.words, style = T.body(15.sp, FontWeight.Bold).copy(color = ink), maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
                    )
                    if (c.ticked) Icon(Ic.check, "Сделано", tint = ink, modifier = Modifier.size(18.dp))
                }
            }
        },
    ) { m, c ->
        val max = c.maxWidth
        val gap = small.roundToPx()
        val least = m.map { it.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(max) }
        val room = max - gap * (m.size - 1)
        val wanted = m.indices.map { maxOf(least[it], room * list[it].minutes / longest) }
        if (least.sum() <= room) {
            // Over the room, what stands over the words gives way, by its share.
            val over = wanted.sum() - room
            val spare = wanted.sum() - least.sum()
            val placed = m.mapIndexed { i, x ->
                val w = if (over > 0 && spare > 0) wanted[i] - ((wanted[i] - least[i]).toLong() * over / spare).toInt() else wanted[i]
                x.measure(Constraints.fixedWidth(w.coerceAtMost(max)))
            }
            layout(max, placed.maxOf { it.height }) {
                var x = 0
                placed.forEach { it.place(x, 0); x += it.width + gap }
            }
        } else {
            val placed = m.mapIndexed { i, x -> x.measure(Constraints.fixedWidth(wanted[i].coerceAtMost(max))) }
            layout(max, placed.sumOf { it.height } + gap * (m.size - 1)) {
                var y = 0
                placed.forEach { it.place(0, y); y += it.height + gap }
            }
        }
    }
}

private val CapsuleHeight = 44.dp
