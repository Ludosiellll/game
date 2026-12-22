package forma.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.LiftPlan
import forma.app.data.Settings
import forma.app.data.WorkoutEntity
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.components.FCard
import forma.app.ui.components.Fold
import forma.app.ui.components.gymLine
import forma.app.ui.components.GhostButton
import forma.app.ui.components.Hairline
import forma.app.ui.components.NumText
import forma.app.ui.components.RoundIcon
import forma.app.ui.components.SectionLabel
import forma.app.ui.components.TopBar
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.core.plan.DayReasons
import forma.core.plan.Focus
import forma.core.plan.PlannedSession
import forma.core.plan.Program
import forma.core.plan.ProgramGenerator
import forma.core.plan.SessionKind
import forma.core.run.RunExplain
import forma.core.run.RunType
import forma.core.run.RunWorkout
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.launch

/**
 * A day of the plan in full: each session as it will be (the run's parts, laps and paces; the gym's exercises and
 * weights), what it is for, what it trains, how not to spoil it, how the plan moves on from it — and why it sits on this
 * day. Opened from the plan's week and from the days on the main screen.
 */
@Composable
fun DayScreen(date: LocalDate) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val today = forma.app.ui.rememberToday(repo)
    val program by repo.store.program.collectAsState(initial = null)
    val profile by repo.store.profile.collectAsState(initial = null)
    val settings by repo.store.settings.collectAsState(initial = Settings())
    val monday = remember(date) { date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    val week by remember(monday) { repo.weekFlow(monday) }.collectAsState(initial = emptyList())
    val p = program ?: return
    val item = week.firstOrNull { it.date == date }
    val paused = repo.paused(settings, date)
    // A pause day holds no sessions: the plan stands.
    val sessions = if (paused) emptyList() else item?.planned ?: p.on(date, settings.daySwaps)
    val runState by repo.store.runState.collectAsState(initial = null)
    val trialOn by produceState<LocalDate?>(null, p, today, runState) { value = repo.trialDay(today) }
    // A missed session of this week that today (a free day) can take: offered on its own day too.
    val catchUp by produceState<forma.core.plan.CatchUp.Suggestion?>(null, week, settings, today) { value = repo.catchUp(today) }
    // The hard run moved a day later on the missed «Низ» card (research D1, 25 November): said on both of its days.
    val moved by produceState<forma.app.data.MovedRun?>(null, week, settings, today) { value = repo.movedRun(today) }
    val mv = moved
    val movedAway = mv != null && mv.from == date.toEpochDay()
    // Never into an unfinished session of another day or another session: asked about first.
    val startLift = rememberLiftStart(today, nav::push)
    fun doToday(s: PlannedSession, instead: Boolean = false) {
        if (s.isRun) scope.launch { nav.push(Screen.RunSetup(repo.runFor(s.kind, today).let { if (instead) it.copy(instead = true) else it }, s.kind)) }
        else startLift(s.templateId!!, false)
    }
    // A hard run as things stand: after a long break the hard sessions are easy runs for a while, and before running
    // continuously every run is run/walk (as runFor builds them).
    val hard: (PlannedSession) -> Boolean = { s ->
        val st = runState?.let { forma.core.run.RunPlan.withBreak(it, date.toEpochDay()) }
        s.isHardRun && (st == null || (st.canRunContinuously && !(s.kind == forma.core.plan.SessionKind.RUN_QUALITY && st.returnEasy > 0)))
    }
    val title = when (date) {
        today -> "Сегодня"
        today.plusDays(1) -> "Завтра"
        today.minusDays(1) -> "Вчера"
        else -> null
    }
    ScrollScreen {
        // "Завтра" over "Четверг, 15 октября"; a day further off is its name over its date.
        TopBar(title ?: DAY_FULL[date.dayOfWeek.value - 1], if (title != null) dateLine(date) else shortDate(date), onBack = { nav.back() }) {
            // The days around it, one tap away, where the day's own name is (two wide buttons stood under everything).
            RoundIcon(Ic.back, "Предыдущий день", { nav.replaceTop(Screen.Day(date.minusDays(1).toEpochDay())) }, size = 44.dp)
            RoundIcon(Ic.chevron, "Следующий день", { nav.replaceTop(Screen.Day(date.plusDays(1).toEpochDay())) }, size = 44.dp)
        }
        if (paused) {
            forma.app.ui.components.Banner("Пауза: в этот день тренировок нет, план ждёт.", F.c.warn)
        } else if (sessions.isEmpty() && item?.offPlan.isNullOrEmpty()) {
            Text("По плану отдых", style = T.title(20.sp))
        }
        // The gym and a run on one day: which first and why; one of them done — how to do the other.
        val order by produceState<forma.app.data.DayOrder?>(null, date, sessions, settings) { value = if (paused) null else repo.dayOrder(date) }
        val shownOrder = order?.takeIf { !(movedAway && it.run.kind == SessionKind.RUN_QUALITY) }
        shownOrder?.let { o ->
            OrderCard(o, runDone = item?.isDone(o.run) == true, liftDone = item?.isDone(o.lift) == true)
        }
        // The day the moved hard run is run on: it goes first, before the day's own sessions.
        if (mv != null && mv.to == date.toEpochDay() && !paused) {
            MovedRunCard(LocalDate.ofEpochDay(mv.from), away = false, isToday = date == today, gym = sessions.any { it.kind == SessionKind.LIFT }, onClick = null)
        }
        // What each session of the day is for, gathered for the one «Почему так» under them.
        val whys = remember(date) { androidx.compose.runtime.mutableStateMapOf<PlannedSession, DayWhy>() }
        val inOrder = order?.ordered(sessions) ?: sessions
        inOrder.forEach { s ->
            val done = item?.doneFor(s)
            val later = item?.doneLaterFor(s)
            // Missed: a day already over, of the plan as it was then (not a day before the plan was made).
            val missed = done == null && later == null && date.isBefore(today) && p.createdEpochDay?.let { date.toEpochDay() >= it } != false
            // Its own day of the moved hard run: where it went, not «Пропущено».
            val awayTo = mv?.to?.takeIf { movedAway && s.kind == SessionKind.RUN_QUALITY && done == null && later == null }
            val offered = missed && catchUp?.let { it.session == s && it.plannedOn == date.dayOfWeek.value && monday.plusDays(6) >= today } == true
            when {
                awayTo != null -> MovedRunCard(LocalDate.ofEpochDay(awayTo), away = true, isToday = date == today, gym = false, onClick = null)
                later != null || missed -> NotOnItsDayCard(
                    s, p, later,
                    // Only this week's: catch-up does not reach back into the weeks before.
                    canCatchUp = offered,
                    thisWeek = !today.isAfter(monday.plusDays(6)),
                    easy = catchUp?.easy == true,
                    // Owed legs before tomorrow's hard run: the same two choices as on «Сегодня».
                    choice = catchUp?.takeIf { offered && it.beforeHard },
                    today = today,
                    onPick = { move ->
                        scope.launch {
                            repo.chooseForLegs(today, move)
                            startLift(s.templateId!!, false)
                        }
                    },
                ) { if (catchUp?.easy == true) doToday(PlannedSession(SessionKind.RUN_EASY), instead = true) else doToday(s) }
                s.isRun -> DayRunCard(s, date, done, trial = date == trialOn, goal = profile?.runGoal) { whys[s] = it }
                else -> DayLiftCard(s, p, date, done, hardRun = sessions.any(hard)) { whys[s] = it }
            }
        }
        // Done beyond the plan of the day: a missed session caught up, or one extra — on a pause day too.
        item?.offPlan?.forEach { w -> OffPlanCard(w, item.catchUps[w.id]) }
        // Of the day as its week stands (days changed places for the week), with the days around it by their dates.
        val reasons = if (paused) emptyList() else DayReasons.of(p, date, settings.daySwaps, hard)
        // Everything that explains the day behind one row at its end (22 December: three rows of «Зачем…» and «Почему…»
        // stood among the sessions).
        val told = inOrder.mapNotNull { whys[it] }
        val both = inOrder.count { item?.isDone(it) == true } == 0
        val options = shownOrder?.takeIf { both }?.advice?.options.orEmpty()
        if (reasons.isNotEmpty() || told.isNotEmpty()) Fold("Почему так", gap = 14.dp) {
            told.forEach { w ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(w.title, style = T.body(16.sp, FontWeight.ExtraBold))
                    w.lines.forEach { (name, text) -> Explained(name, text) }
                }
            }
            if (reasons.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Почему в этот день", style = T.body(16.sp, FontWeight.ExtraBold))
                reasons.forEach { Text(it, style = T.secondary(14.sp)) }
            }
            if (options.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Как ещё можно", style = T.body(16.sp, FontWeight.ExtraBold))
                options.forEach { Text(it, style = T.secondary(14.sp)) }
            }
        }
    }
}

/** What a session of the day is for: its name and the lines under it, for the day's «Почему так». */
private data class DayWhy(val title: String, val lines: List<Pair<String, String>>)

/**
 * A planned session of a day already over that was not done on it: caught up later in the week ([later]: "Сделано в ср"
 * with what was done), or missed — said so, never as if still ahead; [canCatchUp]: today is a free day it fits.
 * [choice]: legs owed before tomorrow's hard run, offered with that run easy or moved ([onPick], as on «Сегодня»).
 */
@Composable
private fun NotOnItsDayCard(
    s: PlannedSession, p: Program, later: WorkoutEntity?, canCatchUp: Boolean, thisWeek: Boolean, easy: Boolean = false,
    choice: forma.core.plan.CatchUp.Suggestion? = null, today: LocalDate? = null, onPick: (Boolean) -> Unit = {}, onToday: () -> Unit,
) {
    val color = if (s.isRun) F.c.endurance else F.c.strength
    val title = sessionTitle(s, p)
    FCard(gap = 10.dp) {
        SessionHead(title, s.isRun)
        if (later != null) {
            DoneLaterLine(later)
            if (later.kind == forma.app.data.Kind.LIFT) DoneLiftDetails(later, max = 3) else DoneRunDetails(later)
            return@FCard
        }
        SectionLabel("Пропущено", color = F.c.bad)
        when {
            canCatchUp && choice != null && today != null -> LegsOwedChoice(choice, title, today, gymLine(p, s.templateId), onPick)
            canCatchUp && easy -> {
                Text("Сегодня эту пробежку можно сделать только лёгким бегом, засчитается за этот день.", style = T.secondary(14.sp))
                forma.app.ui.components.PrimaryButton("Лёгкий бег сегодня", onToday, Modifier.fillMaxWidth(), color = color, textColor = F.c.onData)
            }
            canCatchUp -> {
                Text("Сегодня у тебя свободный день. Эту тренировку можно сделать сегодня, соседним она не помешает.", style = T.secondary(14.sp))
                forma.app.ui.components.PrimaryButton("Сделать сегодня", onToday, Modifier.fillMaxWidth(), color = color, textColor = F.c.onData)
            }
            thisWeek -> Text(
                "Можно сделать в свободный день на этой неделе. Подходящий день подскажет экран «Сегодня».",
                style = T.secondary(14.sp),
            )
            else -> Text("Неделя прошла, догонять не нужно.", style = T.secondary(14.sp))
        }
    }
}

/** The name of a session with its sign: the dumbbell or the runner says the kind, no caption over it. */
@Composable
private fun SessionHead(title: String, run: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (run) Ic.run else Ic.dumbbell, if (run) "Бег" else "Зал", tint = if (run) F.c.endurance else F.c.strength, modifier = Modifier.size(20.dp))
        Text(title, style = T.title(22.sp), modifier = Modifier.weight(1f))
    }
}

/** Done, with what was done under it. */
@Composable
private fun DoneLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Ic.check, null, tint = F.c.good, modifier = Modifier.size(18.dp))
        Text(text, style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.good))
    }
}

/**
 * A run of the day: as it will be, and the words behind it. Done already — the run as it was run that day, one tap from
 * its story; a free run in its place — said as it is.
 */
@Composable
private fun DayRunCard(
    s: PlannedSession, date: LocalDate, done: WorkoutEntity?, trial: Boolean, goal: forma.core.model.RunGoal?, onWhy: (DayWhy) -> Unit,
) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    // A free run done in its place (on a hard day): said as it is, as on the main screen — the planned one was not run,
    // and which one it would have been (the trial or what follows it) has moved on with the plan.
    if (done != null && done.templateId == RunType.FREE.name) {
        FCard(gap = 10.dp) {
            SessionHead(done.title, run = true)
            DoneLine("Сделано вместо плановой")
            if (s.kind == forma.core.plan.SessionKind.RUN_QUALITY) {
                Text("Тяжёлая тренировка перешла на следующий тяжёлый день.", style = T.secondary(14.sp))
            }
            GhostButton("Разбор пробежки", { nav.push(Screen.HistoryItem(done.id)) }, Modifier.fillMaxWidth(), height = 48.dp)
        }
        return
    }
    // Done: the run as planned that day (the plan has moved on since — it holds the next session now). Ahead: as the plan
    // holds it now.
    val w by produceState<RunWorkout?>(null, s.kind, date, trial, done?.id) {
        value = done?.let { repo.runPlanOf(it.id) } ?: repo.runFor(s.kind, date, trial = trial)
    }
    val workout = w ?: return
    val why = remember(workout, goal) { RunExplain.of(workout, goal) }
    LaunchedEffect(workout, why, done == null) {
        onWhy(
            DayWhy(
                workout.title,
                listOfNotNull(
                    "Зачем" to why.purpose, "Что даёт телу" to why.body, ("Что дальше" to why.next).takeIf { done == null },
                    "Восстановление" to "Обычно за ${RunExplain.recoveryWords(why.recoveryHours)}.",
                ),
            ),
        )
    }
    // An easy run is one stretch and its title has the minutes: the limit alone, large, in place of a table of one row.
    val single = workout.segments.size == 1
    FCard(gap = 10.dp) {
        SessionHead(workout.title, run = true)
        if (done != null) {
            DoneLine("Сделано")
            DoneRunDetails(done)
        }
        val limit = if (single) forma.app.ui.RunHow.short(workout) else ""
        if (limit.isNotEmpty() && done == null) Text(limit, style = T.body(17.sp, FontWeight.SemiBold))
        else if (!workout.isOpenEnded) {
            // An easy run has its minutes in the title; a run of parts says how long it takes in all.
            if (done == null) Text("Всего ${workout.totalSeconds / 60}\u00A0мин", style = T.secondary(15.sp))
            Column {
                groupSegments(workout).forEach { (name, detail, target) ->
                    Hairline()
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(name, style = T.body(15.sp, FontWeight.SemiBold))
                            if (target != null) NumText(target, style = T.secondary(13.sp))
                        }
                        NumText(detail, style = T.number(14.sp, FontWeight.Bold).copy(color = F.c.text2))
                    }
                }
            }
        }
        // How to run it: for a run ahead. What it is for and what follows: a tap away (22 December: five paragraphs under
        // every run of every day stood between the runner and the rest of the day).
        // The limit over it said once: «Круг не быстрее 1:19», then «Круг — не быстрее 1:19. Если быстрее…» under the note.
        if (done == null) listOf(workout.note, why.how.takeIf { limit.isEmpty() }.orEmpty()).filter { it.isNotBlank() }.forEach { Text(it, style = T.secondary(15.sp)) }
    }
}

/** The gym session of the day: its exercises and weights, what the session is for, where the cycle is. */
@Composable
private fun DayLiftCard(s: PlannedSession, p: Program, date: LocalDate, done: WorkoutEntity?, hardRun: Boolean, onWhy: (DayWhy) -> Unit) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val plan by produceState<LiftPlan?>(null, s.templateId, date, done?.id) {
        value = if (done != null) null else runCatching { repo.liftPlan(s.templateId!!, date) }.getOrNull()
    }
    val template = p.templates.firstOrNull { it.id == s.templateId }
    // The cycle's week stands on «План», the goal in the profile: here what this session is for and what follows it.
    LaunchedEffect(template, hardRun) {
        onWhy(
            DayWhy(
                sessionTitle(s, p),
                listOfNotNull(
                    template?.let { "Зачем" to focusWhy(it.focus, hardRun) },
                    "Что дальше" to "Если все повторы сделаны с запасом, вес растёт. Если не хватило, тот же вес ещё раз или чуть легче.",
                ),
            ),
        )
    }
    FCard(gap = 10.dp) {
        SessionHead(sessionTitle(s, p), run = false)
        if (done != null) {
            DoneLine(if (done.templateId != s.templateId) "Сделано: ${done.title}" else "Сделано")
            // What was done that day (its own plan and sets), not the session the plan holds now.
            DoneLiftDetails(done)
        }
        if (done == null) plan?.let { lp ->
            Column {
                lp.items.forEach { item ->
                    Hairline()
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(item.name, style = T.body(15.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f))
                        NumText(prescriptionShort(item.prescription.sets, item.prescription.reps, item.prescription.weight, item.slot.exerciseId), style = T.number(14.sp, FontWeight.Bold))
                    }
                }
            }
        }
    }
}

@Composable
private fun Explained(title: String, text: String) {
    if (text.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = T.body(14.sp, FontWeight.Bold))
        Text(text, style = T.secondary(14.sp))
    }
}

/** What a gym session works; [hardRun]: the day also has a hard run. */
private fun focusWhy(f: Focus, hardRun: Boolean): String = when (f) {
    Focus.UPPER -> "Верх тела: грудь, спина, плечи, руки. Бегу почти не мешает" + if (hardRun) ", поэтому стоит в день тяжёлого бега." else "."
    Focus.LOWER -> "Низ тела: ноги, ягодицы, пресс и спина. Сильные ноги делают бег легче. Тяжёлые " +
        "тренировки ног стоят подальше от тяжёлого бега."
    Focus.FULL -> "Всё тело: главные упражнения за одну тренировку."
}

/**
 * Where the lifting cycle is in the week of [date]: the week of the block and how it differs, the same words as the plan's
 * cycle card. The reserve is said as a fact, never as a number to add: the plan's rows and the workout give this week's
 * own (23 November: «оставляй на 1 повтор больше», added once more to the workout's «ещё 3», made 4). [reactive]: the
 * Monday of a lighter week the app set itself (weights stepping back).
 */
/** «Неделя 2 из 4» of the gym's cycle; without one, the week since the plan began. */
internal fun weekLabel(p: Program, date: LocalDate): String =
    if (p.blockWeeks > 0 && p.templates.isNotEmpty()) "Неделя ${(ProgramGenerator.weekIndex(p, date) - 1) % p.blockWeeks + 1} из ${p.blockWeeks}"
    else "Неделя ${ProgramGenerator.programWeek(p, date)}"

internal fun cycleWords(p: Program, date: LocalDate, reactive: Long?, moved: Long? = null): Pair<Int, String>? {
    if (p.blockWeeks <= 0) return null
    val pos = (ProgramGenerator.weekIndex(p, date) - 1) % p.blockWeeks + 1
    val off = ProgramGenerator.rirOffset(p, date)
    val d = date.toEpochDay()
    return pos to when {
        moved != null && d in moved until moved + 7 ->
            "лёгкая неделя сдвинулась на следующую, потому что в этом цикле много пропусков. " +
                if (off < 0) "Эта неделя самая тяжёлая в цикле, запас в подходах чуть меньше обычного." else "Эта неделя обычная."
        pos == p.blockWeeks && reactive != null && d in reactive until reactive + 7 ->
            "лёгкая неделя раньше плана, потому что веса пошли назад. Вдвое меньше подходов и вес на 10\u00A0% легче, потом новый цикл."
        pos == p.blockWeeks -> "лёгкая неделя. Вдвое меньше подходов и вес на 10\u00A0% легче. Потом новый цикл с тех же весов."
        reactive != null && d in reactive - 7 until reactive -> "обычная неделя. Следующая будет лёгкой, потому что веса пошли назад."
        off > 0 -> "запас в подходах чуть больше обычного."
        off < 0 -> "самая тяжёлая неделя цикла, запас в подходах чуть меньше обычного. Следующая неделя лёгкая."
        else -> "обычная неделя."
    }
}

/**
 * A day with the gym and a run: which first and why, with the tips of the day; with one of them done, how to do the
 * other; nothing once both are done.
 */
@Composable
internal fun OrderCard(order: forma.app.data.DayOrder, runDone: Boolean, liftDone: Boolean) {
    if (runDone && liftDone) return
    val after = when {
        runDone -> forma.core.plan.SessionOrder.afterFirst(order.day, runDone = true)
        liftDone -> forma.core.plan.SessionOrder.afterFirst(order.day, runDone = false)
        else -> null
    }
    if ((runDone || liftDone) && after == null) return
    FCard(gap = 6.dp) {
        if (after != null) {
            Text(after, style = T.body(15.sp))
        } else {
            Text(forma.core.plan.SessionOrder.words(order.advice).trimEnd('.'), style = T.body(17.sp, FontWeight.ExtraBold))
            Text(order.advice.why, style = T.secondary(15.sp))
            order.advice.tips.forEach { Text(it, style = T.secondary(15.sp)) }
        }
    }
}

