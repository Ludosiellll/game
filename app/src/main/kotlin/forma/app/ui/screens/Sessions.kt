package forma.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.LiftItem
import forma.app.data.TrainingRepository
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.components.DepartureRow
import forma.app.ui.components.FitTitle
import forma.app.ui.components.LineBadge
import forma.app.ui.components.Stop
import forma.app.ui.components.gymLine
import forma.app.ui.components.lineLetter
import forma.app.ui.components.lineName
import forma.app.ui.components.onLine
import forma.app.ui.components.runLine
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.LinePaint
import forma.app.ui.theme.T
import forma.core.plan.PlannedSession
import forma.core.plan.Program
import forma.core.plan.SessionKind
import forma.core.plan.SessionTime
import forma.core.plan.Templates
import forma.core.run.RunWorkout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** The session's parts as stops on its line: the name and the figure at the right. [ticked]: done, a tick in each. */
@Composable
fun Stops(rows: List<Pair<String, String?>>, line: Color, hole: Color, text: Color, ticked: Boolean = false) {
    Column {
        rows.forEachIndexed { i, (name, value) ->
            Stop(
                name, value, mark = line, hole = hole, text = text, ticked = ticked, small = !ticked, minHeight = if (ticked) 40.dp else 36.dp,
                above = line.takeIf { i > 0 }, below = line.takeIf { i < rows.lastIndex },
            )
        }
    }
}

/** Words under a stop, with its line going on beside them to the next ([line]; null under the last one). */
@Composable
fun StopWords(line: Color?, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().onLine(line, line).padding(start = 38.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp), content = content,
)

/** The exercises of a gym session as its stops: «Подтягивания», «3×7 · +15 кг». */
fun liftStops(items: List<LiftItem>): List<Pair<String, String?>> = items.map {
    it.name to prescriptionShort(it.prescription.sets, it.prescription.reps, it.prescription.weight, it.slot.exerciseId)
}

private val WHOLE_MINUTES = Regex("(?<![:\\d])(\\d+):00(?!:)")

/**
 * The parts of a run as its stops: «Разминка», «12 мин»; the reps with the lap or pace to keep at the right. Minutes as
 * minutes: «Разминка 12:00» read as a warm-up at noon.
 */
internal fun runStops(w: RunWorkout): List<Pair<String, String?>> = groupSegments(w).map { (name, detail, target) ->
    val size = detail.replace(WHOLE_MINUTES, "$1\u00A0мин")
    if (target != null) "$name $size" to target else name to size
}

/** The name of a run without its size, which the minutes and the stops say: «Темп цели · 6 × 1 круг» — «Темп цели». */
internal fun runName(w: RunWorkout): String = w.title.substringBefore(" · ")

/** The head of a session on the page itself: its badge, its name, [under] it a word on it, the minutes at the right. */
@Composable
fun SessionHead(letter: String?, name: String, paint: LinePaint, minutes: Int?, under: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LineBadge(letter, paint.fill, paint.ink, 40.dp)
        Column(Modifier.weight(1f)) {
            FitTitle(name, T.title(22.sp), Modifier.semantics { heading() })
            under?.invoke()
        }
        if (minutes != null) Text("$minutes\u00A0мин", style = T.body(15.sp).copy(color = F.c.text2))
    }
}

/** A session done: its badge and name, «Сделано» and how long it took. */
@Composable
fun DoneHead(letter: String?, name: String, paint: LinePaint, minutes: Int?, done: String = "Сделано") = SessionHead(letter, name, paint, minutes) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Ic.check, null, tint = F.c.good, modifier = Modifier.size(16.dp))
        Text(done, style = T.body(15.sp, FontWeight.SemiBold).copy(color = F.c.good))
    }
}

/** A session of a day to come, as a row of «Сегодня» names it. [run]: as it will be. */
private data class Departure(val date: LocalDate, val session: PlannedSession, val run: RunWorkout?, val minutes: Int?)

/** The sessions of the next days are listed until there are this many. */
private const val DEPARTURES = 3

/**
 * The next sessions of the plan after [today], a row of its line's colour each: the day, the session, the minutes. Whole
 * days, until [DEPARTURES] rows are there. A session done ahead is not next; the hard run moved stands on its new day.
 */
@Composable
fun NextSessions(today: LocalDate) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val program by repo.store.program.collectAsState(initial = null)
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week by remember(monday) { repo.weekFlow(monday) }.collectAsState(initial = emptyList())
    val p = program ?: return
    val hard = PlannedSession(SessionKind.RUN_QUALITY)
    val moved = settings.movedRun?.takeIf { m ->
        m.to >= today.toEpochDay() && week.firstOrNull { it.date.toEpochDay() == m.from }?.isDone(hard) != true
    }
    fun left(d: LocalDate): List<PlannedSession> {
        // The date as its week stands: days changed places for a week hold each other's sessions.
        val own = p.on(d, settings.daySwaps).let { l -> if (moved?.from == d.toEpochDay()) l - hard else l }
        return (if (moved?.to == d.toEpochDay()) listOf(hard) + own else own).filter { s -> week.firstOrNull { it.date == d }?.isDone(s) != true }
    }
    val rows by produceState<List<Departure>>(emptyList(), p, today, settings, week) {
        // Off the main thread: a plan is worked out for every row.
        value = withContext(Dispatchers.Default) {
            // A due trial only if that day is the one it falls on (not one today still holds).
            val trialOn = repo.trialDay(today)
            val out = mutableListOf<Departure>()
            for (n in 1..14) {
                if (out.size >= DEPARTURES) break
                val d = today.plusDays(n.toLong())
                if (repo.paused(settings, d)) continue
                val sessions = left(d)
                val order = if (sessions.size > 1) repo.dayOrder(d) else null
                (order?.ordered(sessions) ?: sessions).forEach { s ->
                    val run = if (s.isRun) repo.runFor(s.kind, d, trial = d == trialOn) else null
                    out += Departure(d, s, run, run?.let { it.totalSeconds / 60 } ?: liftMinutes(repo, p, s, d))
                }
            }
            out
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, r ->
            val title = r.run?.let(::runName) ?: sessionTitle(r.session, p)
            DepartureRow(
                dayShort(r.date.dayOfWeek).takeIf { i == 0 || rows[i - 1].date != r.date },
                if (r.session.isRun) null else lineLetter(title), if (r.session.isRun) title else lineName(title), r.minutes,
                if (r.session.isRun) runLine() else gymLine(p, r.session.templateId),
            ) { nav.push(Screen.Day(r.date.toEpochDay())) }
        }
    }
}

/** About how long the gym session [s] takes on [d], minutes to the nearest five. */
internal suspend fun liftMinutes(repo: TrainingRepository, p: Program, s: PlannedSession, d: LocalDate): Int? =
    runCatching { SessionTime.round(TrainingRepository.estimateOf(repo.liftPlan(s.templateId!!, d))) }.getOrNull()
        ?: p.templates.firstOrNull { it.id == s.templateId }?.let { SessionTime.round(Templates.minutes(it).toDouble()) }
