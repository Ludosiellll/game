package forma.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.DayItem
import forma.app.data.Feel
import forma.app.data.WorkoutEntity
import forma.app.data.LiftPlan
import forma.app.data.LiftState
import forma.app.run.RunSession
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.components.FitTitle
import forma.app.ui.components.Banner
import forma.app.ui.components.Dot
import forma.app.ui.components.FCard
import forma.app.ui.components.GhostButton
import forma.app.ui.components.PrimaryButton
import forma.app.ui.components.SectionLabel
import forma.app.ui.components.StatTile
import forma.app.ui.components.NameValue
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.app.ui.theme.titleText
import forma.app.ui.theme.labelText
import androidx.compose.ui.semantics.heading
import forma.app.ui.components.Choice
import forma.app.ui.components.LineButton
import forma.app.ui.components.LineFold
import forma.app.ui.components.Slab
import forma.app.ui.components.SlabHead
import forma.app.ui.components.gymLine
import forma.app.ui.components.lineLetter
import forma.app.ui.components.lineName
import forma.app.ui.components.runLine
import forma.app.ui.theme.LinePaint
import forma.core.analytics.Stats
import forma.core.load.TrainingLoad
import forma.core.plan.CatchUp
import forma.core.plan.PlannedSession
import forma.core.plan.Program
import forma.core.plan.ProgramGenerator
import forma.core.plan.SessionKind
import forma.core.plan.Templates
import forma.core.run.RunPlan
import forma.core.run.RunTracker
import forma.core.run.RunWorkout
import forma.core.run.Vdot
import forma.core.text.Ru
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

@Composable
fun TodayScreen() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val today = forma.app.ui.rememberToday(repo)
    // A new week while the app stays open: a lighter week the block did not earn moves on (as on start).
    androidx.compose.runtime.LaunchedEffect(today) { repo.moveUnearnedLighterWeek(today) }
    val monday = remember(today) { today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    val program by repo.store.program.collectAsState(initial = null)
    val runState by repo.store.runState.collectAsState(initial = null)
    val me = repo.store.profile.collectAsState(initial = null).value
    val runGoal = me?.runGoal
    val liftState by repo.store.liftState.collectAsState(initial = LiftState())
    val week by remember(monday) { repo.weekFlow(monday) }.collectAsState(initial = emptyList())
    val active by remember { repo.db.workouts().observeActive() }.collectAsState(initial = null)
    val run by RunSession.ui.collectAsState()
    val loads by remember { repo.dailyLoads() }.collectAsState(initial = emptyMap())
    val rows by remember { repo.setRows() }.collectAsState(initial = emptyList())
    val bw by remember { repo.bodyWeightLookup() }.collectAsState(initial = { _: Long -> 75.0 })
    var pickTemplate by remember { mutableStateOf(false) }
    var askNotSick by remember { mutableStateOf(false) }
    // One start at a time, and never silently into an unfinished one of another session or another day.
    val startLift = rememberLiftStart(today, nav::push)
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    // Kept for the day in the settings: the second session of the day and a return to this screen follow it too.
    val feel = settings.feelOn(today)
    fun setFeel(f: Feel) {
        scope.launch { repo.updateSettings { it.withFeel(today, f) } }
    }
    val catchUp by produceState<CatchUp.Suggestion?>(null, week, settings, today) { value = repo.catchUp(today) }
    // The hard run moved a day later on the missed «Низ» card, while it is still to run (research D1, 25 November).
    val moved by produceState<forma.app.data.MovedRun?>(null, week, settings, today) { value = repo.movedRun(today) }
    // Being sick lately changes the day's sessions and the trial; «Снять отметку «Болею»» changes them back on this screen.
    val sick = repo.sickEnd(settings, today)
    val trialOn by produceState<LocalDate?>(null, program, today, week, sick) { value = repo.trialDay(today) }
    // Back from being sick: the first runs easy, the first gym session lighter — said above the day's sessions.
    val afterSick by produceState<String?>(null, today, week, feel, settings) {
        val runs = repo.easyAfterSick(today)
        val lift = repo.liftAfterSick(today)
        value = if (runs == 0 && !lift || feel == Feel.SICK) null else "После болезни " + listOfNotNull(
            if (runs > 0) "ещё $runs ${Ru.plural(runs, "лёгкая пробежка", "лёгкие пробежки", "лёгких пробежек")}" else null,
            if (lift) "первая силовая полегче" else null,
        ).joinToString(", ") + ". Станет хуже, снова отметь «Болею»."
    }

    val p = program ?: return
    // The app's own lighter week and one asked of the coach are the gym's too, blocks or not (as the sessions are).
    val deload = ProgramGenerator.isDeloadWeek(p, today) ||
        listOfNotNull(liftState.reactiveDeloadStart, liftState.askedDeloadStart).any { today.toEpochDay() in it until it + 7 }
    val gym = p.week.days.any { d -> d.sessions.any { it.kind == SessionKind.LIFT } }
    val runs = p.week.days.any { d -> d.sessions.any { it.isRun } }
    val runCutback = runs && ProgramGenerator.isRunCutbackWeek(p, today)
    val todayItem = week.firstOrNull { it.date == today }
    // The week's count is of this plan's days: the days before it was made (a copy on Thursday, new days mid-week) are
    // «до начала плана» on the strip, not sessions to do.
    val planWeek = week.filter { d -> p.createdEpochDay?.let { d.date.toEpochDay() >= it } != false }

    ScrollScreen {
        // The same window as on Progress → Нагрузка, so "Свежесть" reads the same number on both screens.
        // The same base as the coach and «Прогресс»: the plan while history is short, days ill left out.
        val loadBase by remember { repo.loadBase() }.collectAsState(initial = forma.core.load.LoadBase())
        val loadSeries = remember(loads, today, loadBase) {
            TrainingLoad.series(loads, today.minusDays(120), today, loadBase)
        }
        val history = TrainingLoad.hasHistory(loads, today)
        val form = loadSeries.lastOrNull()?.takeIf { history }?.formPct
        // The rest line is the person's own once their sessions show where things stop going well.
        val story by remember(today) { repo.loadStory(today) }.collectAsState(initial = null)
        val restLine = story?.personal?.restBelow ?: forma.core.load.LoadStory.COMMON_REST
        // The same count as on «План» (22 December: «Неделя 11» here, «Неделя 2 из 4» there).
        NameValue(
            Modifier.padding(top = 4.dp), gap = 12.dp, whole = true,
            name = { Text(dateLine(today), Modifier.semantics { heading() }, style = T.title(22.sp)) },
            value = { Text(weekLabel(p, today), style = T.secondary(15.sp)) },
        )
        ScreenHint(Hints.TODAY, Hints.TODAY_TEXT)

        val a = active
        // Through the same question as the day's card: one left open on another day is asked about with its date, never
        // opened silently to take today's sets (the audit of November: last Saturday's «Низ · А» got this Saturday's).
        // Today's own session left open is gone on with from its card below: the banner said the same thing a second time,
        // over a card that offered to start it anew (22 December).
        val openHere = a != null && feel != Feel.SICK && !repo.paused(settings, today) &&
            todayItem?.planned.orEmpty().any { it.kind == SessionKind.LIFT && sameLift(a, it.templateId!!, today) && todayItem?.doneFor(it) == null && todayItem?.doneLaterFor(it) == null }
        if (a != null && !openHere) Banner("Тренировка «${a.title}» не закончена. Продолжить?", F.c.strength, icon = Ic.dumbbell) { startLift(null, false) }
        val r = run
        when {
            r == null -> Unit
            r.state == RunTracker.State.FINISHED ->
                Banner("Пробежка не сохранена · ${Ru.clock(r.elapsedSec)}. Сохранить?", F.c.endurance, icon = Ic.run) { nav.push(Screen.RunDone(0)) }
            r.restored ->
                Banner("Пробежка прервалась на ${Ru.clock(r.elapsedSec)}. Продолжить или закончить?", F.c.warn, icon = Ic.run) { nav.push(Screen.RunActive) }
            else -> Banner("Идёт пробежка · ${Ru.clock(r.elapsedSec)}", F.c.endurance, icon = Ic.run) { nav.push(Screen.RunActive) }
        }
        deloadText(deload && gym, runCutback, ladder = p.week.days.any { d -> d.sessions.any { it.kind == SessionKind.RUN_QUALITY } })?.let { Banner(it, F.c.warn) }

        // The goal race ahead: how far, what the days before it hold; on its day the start.
        me?.runGoal?.takeIf { it.date != null }?.let { g ->
            val raceDone = todayItem?.done?.any { it.kind == forma.app.data.Kind.RUN && it.templateId == forma.core.run.RunType.TEST.name } == true
            // A run planned today becomes the race (its card starts it); on a day without one the race card does.
            val runToday = todayItem?.planned.orEmpty().any { it.isRun }
            RaceCard(g, today, raceDone, runToday) { scope.launch { nav.push(Screen.RunSetup(repo.runFor(SessionKind.RUN_QUALITY, today), SessionKind.RUN_QUALITY)) } }
        }

        // How the day looks in plain words. Once the person has said «Так себе» or «Болею», that answer and its card speak for
        // the day (23 November: «можно в полную» stood over «Сегодня полегче»).
        val mood = moodWords(form?.let { forma.core.load.LoadStory.zone(it, restLine) }).takeIf { feel != Feel.LOW && feel != Feel.SICK && !repo.paused(settings, today) }

        val m = moved
        // The hard run moved off today on the missed «Низ» card: today is without it (run the day after, counted for today).
        val todays = todayItem?.planned.orEmpty().let { l -> if (m?.from == today.toEpochDay()) l - PlannedSession(SessionKind.RUN_QUALITY) else l }
        val extra = todayItem?.offPlan.orEmpty()
        if (mood != null) Text(mood, style = T.body(16.sp))
        // The goal in the gym's day: the test of the max, whatever else the day holds.
        GoalTestDayCard(today)
        // The coach's easy run of today (off the plan), until a run is done today.
        settings.coachRunToday?.takeIf { it.until == today.toEpochDay() && extra.none { w -> w.kind == forma.app.data.Kind.RUN } && !todays.any { it.isRun } }?.let { t ->
            CoachRunCard(t.value) {
                scope.launch {
                    val minutes = t.value.takeIf { it > 0 }
                    val w = repo.runFor(SessionKind.RUN_EASY, today, minutes = minutes)
                    // A hard run missed this week that cannot be today: this easy one is for it. The minutes go along for
                    // the run's road version, built anew on the setup screen.
                    nav.push(Screen.RunSetup(if (catchUp?.easy == true) w.copy(instead = true) else w, SessionKind.RUN_EASY, minutes))
                }
            }
        }
        // The coach's own run for today (its reps, off the ladders), until a run is done today.
        settings.coachRun?.takeIf { it.day == today.toEpochDay() && todayItem?.done.orEmpty().none { w -> w.kind == forma.app.data.Kind.RUN } }?.let { r ->
            val lap = me?.lapMeters
            val w = if (lap != null) forma.core.run.RunPlan.onTrack(r.workout, lap) else r.workout
            CoachOwnRunCard(w, replaces = todays.any { it.isRun }) { nav.push(Screen.RunSetup(w, todays.firstOrNull { it.isRun }?.kind ?: SessionKind.RUN_EASY)) }
        }
        // The moved hard run: on its own day said so, with the way back; on the new day run first, counted for its own.
        if (m != null && !repo.paused(settings, today) && feel != Feel.SICK) when (today.toEpochDay()) {
            m.from -> MovedRunCard(LocalDate.ofEpochDay(m.to), away = true, isToday = true, gym = false) { scope.launch { repo.unmoveRun() } }
            m.to -> MovedRunCard(LocalDate.ofEpochDay(m.from), away = false, isToday = true, gym = todays.any { it.kind == SessionKind.LIFT }) {
                scope.launch { nav.push(Screen.RunSetup(repo.runFor(SessionKind.RUN_QUALITY, today, light = feel == Feel.LOW), SessionKind.RUN_QUALITY)) }
            }
            else -> Unit
        }
        when {
            repo.paused(settings, today) -> {
                // The pause that holds today: a short one an older version began inside a holiday ended days ago.
                val pause = settings.pauseOn(today) ?: listOf(today.toEpochDay(), today.toEpochDay())
                PauseCard(
                    java.time.LocalDate.ofEpochDay(pause[1]),
                    restarts = pause[1] - pause[0] + 1 >= 7,
                    onNotSick = if (repo.sickPauseOn(settings, today)) ({ askNotSick = true }) else null,
                ) { scope.launch { repo.resume(today) } }
                // Trained on a pause day anyway: what was done shows, as it counts in the week.
                extra.forEach { w -> OffPlanCard(w, todayItem?.catchUps?.get(w.id)) }
            }
            todays.isEmpty() && extra.isNotEmpty() -> {
                afterSick?.let { AfterSickNote(it) { askNotSick = true } }
                // A rest day trained on anyway (a missed session caught up, or one extra): said as done, not as rest.
                extra.forEach { w -> OffPlanCard(w, todayItem?.catchUps?.get(w.id)) }
                NextSessions(today)
            }
            // A free day the moved hard run went to: its card above is the day, not a rest day.
            todays.isEmpty() && m?.to == today.toEpochDay() -> afterSick?.let { AfterSickNote(it) { askNotSick = true } }
            todays.isEmpty() -> {
                afterSick?.let { AfterSickNote(it) { askNotSick = true } }
                RestCard(
                    today, p, catchUp,
                    onCatchUp = { s ->
                        scope.launch {
                            if (s.kind == SessionKind.LIFT) startLift(s.templateId!!, false)
                            // The missed hard run as an easy one: marked, so it closes the missed day, not a later easy run.
                            else nav.push(Screen.RunSetup(repo.runFor(s.kind, today).let { if (catchUp?.easy == true && s.kind == SessionKind.RUN_EASY) it.copy(instead = true) else it }, s.kind))
                        }
                    },
                    // Owed legs before tomorrow's hard run: the pick first (that run easy, or the day after), then the lift.
                    onLegsChoice = { s, move ->
                        scope.launch {
                            repo.chooseForLegs(today, move)
                            startLift(s.templateId!!, false)
                        }
                    },
                )
            }
            else -> {
                if (a == null && todays.any { todayItem?.isDone(it) != true }) FeelRow(feel, tired = (form ?: 0.0) < restLine) { setFeel(it) }
                // The gym and a run today: which first and why (how tired, the exercises, the legs of the last days).
                val order by produceState<forma.app.data.DayOrder?>(null, todays, feel, week, sick) { value = repo.dayOrder(today, feel == Feel.LOW) }
                if (feel == Feel.SICK) {
                    SickCard(today, onTrainAnyway = { setFeel(Feel.UNSET) }, onPause = { scope.launch { repo.pause(today, today.plusDays(SICK_PAUSE_DAYS - 1L)) } })
                } else order?.takeIf { it.run in todays }?.let { o -> OrderCard(o, runDone = todayItem?.isDone(o.run) == true, liftDone = todayItem?.isDone(o.lift) == true) }
                afterSick?.let { AfterSickNote(it) { askNotSick = true } }
                val light = feel == Feel.LOW
                val inOrder = if (feel == Feel.SICK) emptyList() else order?.ordered(todays) ?: todays
                // What is done, quietly, then what is to do in its line's colour, and right under it the days that follow.
                val (over, ahead) = inOrder.partition { todayItem?.isDone(it) == true }
                @Composable fun session(s: PlannedSession) {
                    if (s.kind == SessionKind.LIFT) {
                        LiftCard(s, p, today, todayItem?.doneFor(s), light, sick, ahead = todayItem?.doneLaterFor(s), open = openHere && sameLift(a!!, s.templateId!!, today)) {
                            startLift(s.templateId!!, light)
                        }
                    } else {
                        RunCard(s, today, todayItem?.doneFor(s), light, sick, ahead = todayItem?.doneLaterFor(s)) { w -> nav.push(Screen.RunSetup(w, s.kind)) }
                    }
                }
                over.forEach { session(it) }
                extra.forEach { w -> OffPlanCard(w, todayItem?.catchUps?.get(w.id)) }
                if (feel != Feel.SICK) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ahead.forEach { session(it) }
                    NextSessions(today)
                }
            }
        }
        LoopCard()
        RecountCard()
        PicksInvite()
        // Training off the plan, any day (the rest day's card has no buttons of its own): «Другая» only next to a gym
        // session planned today.
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Свободный бег", { nav.push(Screen.RunSetup(repo.freeRun(me?.lapMeters), null)) }, Modifier.weight(1f))
            if (p.templates.isNotEmpty()) GhostButton(
                if (todays.any { it.kind == SessionKind.LIFT }) "Другая силовая" else "Силовая", { pickTemplate = true }, Modifier.weight(1f),
            )
        }
    }

    if (pickTemplate) {
        AlertDialog(
            onDismissRequest = { pickTemplate = false },
            title = { Text("Какую силовую сделать?", style = T.title(20.sp)) },
            text = {
                Column {
                    p.templates.forEach { t ->
                        Text(
                            t.title, style = T.body(17.sp, FontWeight.SemiBold),
                            modifier = Modifier.fillMaxWidth().clickable {
                                pickTemplate = false
                                startLift(t.id, feel == Feel.LOW)
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton({ pickTemplate = false }) { Text("Отмена", style = T.body(15.sp)) } },
            containerColor = F.c.surface,
        )
    }

    if (askNotSick) {
        AlertDialog(
            onDismissRequest = { askNotSick = false },
            title = { Text("Снять отметку «Болею»?", style = T.title(20.sp)) },
            text = {
                Text(
                    "Пауза тоже снимется, эти дни станут обычными пропусками. " +
                        "Бег и зал сразу пойдут по плану.",
                    style = T.secondary(15.sp),
                )
            },
            confirmButton = {
                TextButton({
                    askNotSick = false
                    scope.launch { repo.notSick(today) }
                }) { Text("Снять", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
            },
            dismissButton = { TextButton({ askNotSick = false }) { Text("Отмена", style = T.body(15.sp)) } },
            containerColor = F.c.surface,
        )
    }
}

/** Days a pause from the sick card lasts: today and the two after. */
const val SICK_PAUSE_DAYS = 3

/**
 * The lighter week's banner: the gym's deload ([gym]) and the shorter runs ([runs]) said together when they fall on the
 * same week, each alone otherwise; null in an ordinary week. [ladder]: the week holds hard runs, whose ladder step waits.
 */
fun deloadText(gym: Boolean, runs: Boolean, ladder: Boolean = true): String? = when {
    gym && runs -> "Лёгкая неделя: в зале вдвое меньше подходов и вес на 10\u00A0% легче, пробежки короче. Потом прежние веса."
    gym -> "Лёгкая неделя: вдвое меньше подходов и вес на 10\u00A0% легче. Потом прежние веса."
    runs -> "Лёгкая неделя бега: пробежки короче" + (if (ladder) ", тяжёлые пробежки не усложняются" else "") + "."
    else -> null
}

/** The colour of a freshness zone, the same on the main screen and in Progress: rest and a long break warn. */
@Composable
fun zoneColor(z: forma.core.load.LoadStory.Zone?): Color = when (z) {
    null -> F.c.text2
    forma.core.load.LoadStory.Zone.REST, forma.core.load.LoadStory.Zone.DETRAINING -> F.c.warn
    forma.core.load.LoadStory.Zone.FRESH -> F.c.good
    else -> F.c.text
}

/** "цель 5:30 · запас 3 с" when the forecast is within the goal, "цель 5:30 · без запаса" right on it, "до цели 9 с" when not yet. */
fun goalGap(forecast: Double, goal: Int): String {
    val gap = (forecast - goal).roundToInt()
    fun sec(x: Int) = if (x < 60) "$x с" else Ru.clock(x)
    return when {
        gap < 0 -> "цель ${Ru.clock(goal)} · запас ${sec(-gap)}"
        gap == 0 -> "цель ${Ru.clock(goal)} · без запаса"
        else -> "до цели ${sec(gap)}"
    }
}

/** "сегодня", "завтра", "16 окт", "16 мая": after a number May is said in full. */
fun soonDay(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "сегодня"
    today.plusDays(1) -> "завтра"
    else -> "${d.dayOfMonth} ${if (d.monthValue == 5) "мая" else MONTH_SHORT[d.monthValue - 1]}"
}

/**
 * The week with the hard run on the day it was moved to ([forma.app.data.TrainingRepository.movedRun], while still to run):
 * its own day is not missed, the new one has a run ahead.
 */
internal fun List<DayItem>.withMoved(m: forma.app.data.MovedRun?): List<DayItem> {
    if (m == null) return this
    return map { d ->
        val at = d.planned.indexOfFirst { it.kind == SessionKind.RUN_QUALITY }
        when {
            d.date.toEpochDay() == m.from && at >= 0 -> d.without(at)
            // Last in the row: what is done of the day is kept by the place of its session.
            d.date.toEpochDay() == m.to && at < 0 -> d.copy(planned = d.planned + PlannedSession(SessionKind.RUN_QUALITY))
            else -> d
        }
    }
}

/**
 * What a day of the strip says: done, partly, missed, done off plan, paused, ahead. Days before [since] (the plan's first,
 * epoch day) are never "missed".
 */
fun dayState(d: DayItem, today: LocalDate, since: Long? = null): String {
    val over = d.date.isBefore(today) && (since == null || d.date.toEpochDay() >= since)
    return when {
        d.paused -> if (d.offPlan.isNotEmpty()) "пауза, сделано вне плана" else "пауза"
        d.planned.isNotEmpty() && d.planned.all { d.isDone(it) } -> if (d.offPlan.isNotEmpty()) "сделано, и ещё вне плана" else "сделано"
        d.planned.any { d.isDone(it) } -> if (over) "сделано частично, остальное пропущено" else "сделано частично"
        d.planned.isNotEmpty() && over -> "пропущено"
        d.offPlan.isNotEmpty() -> "сделано вне плана"
        d.planned.isNotEmpty() -> if (d.date.isBefore(today)) "до начала плана" else "впереди"
        else -> "отдых"
    }
}

@Composable
private fun LiftCard(
    s: PlannedSession, program: Program, today: LocalDate, doneAs: WorkoutEntity?, light: Boolean, sick: Long?, ahead: WorkoutEntity? = null,
    open: Boolean = false, onStart: () -> Unit,
) {
    val repo = LocalRepo.current
    val done = doneAs != null
    // Done: what was done (its own plan and sets), not what the plan holds now — that is the next session.
    val plan by produceState<LiftPlan?>(null, s.templateId, today, light, done, sick) {
        value = if (done) null else runCatching { repo.liftPlan(s.templateId!!, today, forceDeload = light) }.getOrNull()
    }
    val t = program.templates.firstOrNull { it.id == s.templateId }
    val minutes = if (doneAs != null) doneAs.durationSec?.let { it / 60 } else plan?.let { forma.core.plan.SessionTime.round(forma.app.data.TrainingRepository.estimateOf(it)) } ?: t?.let { Templates.minutes(it) }
    val title = t?.title ?: "Силовая"
    val line = gymLine(program, s.templateId)
    if (doneAs != null) {
        FCard {
            DoneHead(lineLetter(title), lineName(title), line, minutes, if (doneAs.templateId != s.templateId) "Сделано: ${doneAs.title}" else "Сделано")
            DoneLiftDetails(doneAs)
        }
        return
    }
    if (ahead != null) {
        FCard {
            DoneHead(lineLetter(title), lineName(title), line, null, aheadWords(ahead, s.templateId?.let { it != ahead.templateId } == true))
            Text("Засчитано за сегодня.", style = T.secondary(15.sp))
            GhostButton("Всё равно сделать сегодня", onStart, Modifier.fillMaxWidth())
        }
        return
    }
    val items = plan?.items.orEmpty()
    Slab(line) {
        SlabHead(lineLetter(title), lineName(title), minutes, line)
        Stops(liftStops(items), line.ink, line.fill, line.ink)
        val calib = items.count { it.prescription.calibrate }
        val gentle = items.any { it.prescription.calibrate && it.prescription.rir >= 3 }
        if (calib > 0) Text(
            if (gentle && items.none { it.prescription.weight != null }) "Сегодня подбираем веса, по два подхода. Стоп, когда можешь ещё\u00A03. " +
                "Перед началом 5–10\u00A0минут на дорожке или велосипеде."
            else "Есть новые упражнения. Вес для них подберём по первому подходу.",
            style = T.body(15.sp).copy(color = line.ink),
        )
        LineButton(if (open) "Продолжить" else if (light) "Начать лёгкую" else "Начать", onStart, line, Modifier.fillMaxWidth())
    }
}

/**
 * A session of today done on a day before: «Сделано заранее, в пятницу» (with what was done when it was another
 * workout or run) — it counts for today, as the week shows it.
 */
private fun aheadWords(w: WorkoutEntity, other: Boolean): String =
    "Сделано заранее, ${onDayFull(LocalDate.ofEpochDay(w.epochDay).dayOfWeek)}" + if (other) ": ${w.title}" else ""

fun prescriptionShort(sets: Int, reps: Int, weight: Double?, exerciseId: String): String {
    val ex = forma.core.model.Catalog.find(exerciseId)
    return when {
        ex?.load == forma.core.model.LoadKind.TIMED -> "$sets×${reps} с"
        weight == null -> "$sets×$reps · подбор"
        // The body alone needs no word here; a belt or help does («+15 кг», «помощь 20 кг»).
        ex?.load == forma.core.model.LoadKind.BODYWEIGHT_PLUS && weight == 0.0 -> "$sets×$reps"
        else -> "$sets×$reps · ${forma.app.ui.Texts.load(ex, weight)}"
    }
}

@Composable
private fun RunCard(
    s: PlannedSession, today: LocalDate, doneAs: forma.app.data.WorkoutEntity?, light: Boolean, sick: Long?, ahead: WorkoutEntity? = null,
    onStart: (RunWorkout) -> Unit,
) {
    val done = doneAs != null
    val repo = LocalRepo.current
    // A free run done today in its place (for a trial): said as it is, not as the plan's. Any other run done is the
    // plan's own (the planned one, lighter for a bad day, entered by hand): it shows as it was run, for the plan has
    // moved on since — what it holds now is the next session.
    val other = doneAs != null && doneAs.templateId == forma.core.run.RunType.FREE.name
    val workout by produceState<RunWorkout?>(null, s.kind, today, light, doneAs?.id, sick) {
        value = doneAs?.takeIf { !other }?.let { repo.runPlanOf(it.id) } ?: repo.runFor(s.kind, today, light)
    }
    val w = workout ?: return
    val line = runLine()
    if (doneAs != null) {
        FCard {
            DoneHead(null, if (other) doneAs.title else runName(w), line, null, if (other) "Сделано вместо плановой" else "Сделано")
            if (other && s.kind == SessionKind.RUN_QUALITY) Text("«${w.title}» будет в следующий тяжёлый день.", style = T.secondary(15.sp))
            DoneRunDetails(doneAs)
        }
        return
    }
    // Done ahead on a day before (Saturday's run on Friday): said so, the plan's run still there to do if wanted.
    if (ahead != null) {
        FCard {
            DoneHead(null, runName(w), line, null, aheadWords(ahead, ahead.templateId != w.type.name))
            Text("Засчитано за сегодня.", style = T.secondary(15.sp))
            GhostButton("Всё равно пробежать сегодня", { onStart(w) }, Modifier.fillMaxWidth())
        }
        return
    }
    RunSlab(w) { onStart(w) }
}

/**
 * A run to start, on the running line: its parts as stops with the lap or pace to keep, or, of one stretch, the limit in
 * words; how to run it a tap away (23 November: a twelve-line note pushed «Начать» below the screen). [over]: what stands
 * over the name (moved here, from the coach).
 */
@Composable
internal fun RunSlab(w: RunWorkout, over: String? = null, note: String? = null, start: String = "Начать", onStart: (() -> Unit)?) {
    val line = runLine()
    Slab(line) {
        if (over != null) Text(over, style = T.body(15.sp, FontWeight.SemiBold).copy(color = line.ink))
        SlabHead(null, runName(w), w.totalSeconds / 60, line)
        // «28 мин + 6 ускорений»: the minutes are at the right, what they hold besides is not.
        w.title.substringAfter(" · ", "").takeIf { '+' in it }?.let { Text(it, style = T.body(16.sp, FontWeight.SemiBold).copy(color = line.ink)) }
        val how = forma.app.ui.RunHow.short(w)
        if (w.segments.size > 1) Stops(runStops(w), line.ink, line.fill, line.ink)
        else if (how.isNotEmpty()) Text(how, style = T.body(16.sp, FontWeight.SemiBold).copy(color = line.ink))
        if (note != null) Text(note, style = T.body(15.sp).copy(color = line.ink))
        if (w.note.isNotEmpty()) LineFold("Как бежать", line) { Text(w.note, style = T.body(15.sp).copy(color = line.ink)) }
        if (onStart != null) LineButton(start, onStart, line, Modifier.fillMaxWidth())
    }
}

@Composable
private fun RestCard(
    today: LocalDate, program: Program, catchUp: CatchUp.Suggestion?,
    onCatchUp: (PlannedSession) -> Unit,
    onLegsChoice: (PlannedSession, Boolean) -> Unit,
) {
    Text("Сегодня отдых", style = T.title(32.sp).copy(lineHeight = 38.sp), modifier = Modifier.semantics { heading() })
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (catchUp != null) {
            val s = catchUp.session
            val title = sessionTitle(s, program)
            val line = if (s.isRun) runLine() else gymLine(program, s.templateId)
            Slab(line) {
                SlabHead(if (s.isRun) null else lineLetter(title), if (s.isRun) title else lineName(title), null, line)
                if (catchUp.beforeHard) LegsOwedChoice(catchUp, title, today, line) { move -> onLegsChoice(s, move) }
                else {
                    val missed = "Пропущено ${onDayFull(java.time.DayOfWeek.of(catchUp.plannedOn))}. "
                    Text(
                        missed + if (catchUp.easy) "Сегодня можно только лёгким бегом." else "Завтрашнему плану не помешает.",
                        style = T.body(15.sp).copy(color = line.ink),
                    )
                    LineButton(
                        if (catchUp.easy) "Лёгкий бег сегодня" else "Сделать сегодня",
                        { onCatchUp(if (catchUp.easy) PlannedSession(SessionKind.RUN_EASY) else s) }, line, Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        NextSessions(today)
    }
}

/** The easy run the coach put on today: [minutes] (0 — the plan's easy length). */
@Composable
private fun CoachRunCard(minutes: Int, onStart: () -> Unit) {
    val line = runLine()
    Slab(line) {
        SlabHead(null, "Лёгкий бег", minutes.takeIf { it > 0 }, line)
        Text("От тренера, вне плана. Спокойно, чтобы получалось болтать, без ускорений.", style = T.body(15.sp).copy(color = line.ink))
        LineButton("Начать", onStart, line, Modifier.fillMaxWidth())
    }
}

/**
 * The pick on the card of a missed leg session [c] owed before tomorrow's hard run ([CatchUp.Suggestion.beforeHard]),
 * [today] a free day: the session today with that run easy, or with it run hard the day after ([CatchUp.Suggestion.moveOk]);
 * [onPick] (move) applies the pick and starts the session. Research D1, approved by Denis on 25 November: a Saturday «Низ»
 * missed never came back on Sunday, Monday's hard run stood in the way.
 */
@Composable
internal fun LegsOwedChoice(c: CatchUp.Suggestion, title: String, today: LocalDate, line: LinePaint, onPick: (move: Boolean) -> Unit) {
    val tomorrow = onDayFull(today.plusDays(1).dayOfWeek)
    val after = onDayFull(today.plusDays(2).dayOfWeek)
    val days = c.legsDaysAgo ?: CatchUp.LEGS_OWED
    Text(
        "$days\u00A0${Ru.plural(days, "день", "дня", "дней")} без тренировки ног. Сделай «$title» сегодня, тогда $tomorrow бег только лёгкий" +
            (if (c.moveOk) ", а тяжёлый можно $after" else "") + ".",
        style = T.body(15.sp).copy(color = line.ink),
    )
    LineButton("Лёгкий бег $tomorrow", { onPick(false) }, line, Modifier.fillMaxWidth())
    if (c.moveOk) LineButton("Тяжёлый бег $after", { onPick(true) }, line, Modifier.fillMaxWidth())
}

/**
 * The hard run moved a day later on the missed «Низ» card ([forma.app.data.TrainingRepository.movedRun]). On its own day ([away]):
 * where it went ([other]), counted for this day. On the new day: the run, counted for its own day ([other]), before the
 * gym when the day has one ([gym]). [onClick]: on its own day takes it back, on the new one starts it; null — no button
 * (the day screen of another day).
 */
@Composable
internal fun MovedRunCard(other: LocalDate, away: Boolean, isToday: Boolean, gym: Boolean, onClick: (() -> Unit)?) {
    val line = runLine()
    val own = "за " + onDayFull(other.dayOfWeek).substringAfter(' ')
    if (away) {
        FCard(gap = 8.dp) {
            Text("Тяжёлый бег ${onDayFull(other.dayOfWeek)}", style = T.title(20.sp))
            Text("Засчитается за ${if (isToday) "сегодня" else "этот день"}.", style = T.secondary(15.sp))
            if (onClick != null) GhostButton("Бежать сегодня", onClick, Modifier.fillMaxWidth())
        }
        return
    }
    Slab(line) {
        SlabHead(null, "Тяжёлый бег", null, line)
        Text(if (gym) "Перед залом, засчитается $own." else "Засчитается $own.", style = T.body(15.sp).copy(color = line.ink))
        if (onClick != null) LineButton("Начать", onClick, line, Modifier.fillMaxWidth())
    }
}

/** A run the coach made for today at the person's wish ([forma.app.data.CoachRun]). */
@Composable
private fun CoachOwnRunCard(w: RunWorkout, replaces: Boolean, onStart: () -> Unit) {
    val name = w.title.substringAfter(" · ")
    RunSlab(
        w.copy(title = name), over = "От тренера",
        note = (if (replaces) "Вместо сегодняшней пробежки по плану." else "Вне плана.") + " Сам план не изменится.",
        onStart = onStart,
    )
}

/** How the person feels before the day's session: three answers in one row, no question over them. */
@Composable
private fun FeelRow(feel: Feel, tired: Boolean, onPick: (Feel) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.semantics { contentDescription = "Как ты сегодня?" }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Feel.GOOD to "Хорошо", Feel.LOW to "Так себе", Feel.SICK to "Болею").forEach { (f, label) ->
                Choice(label, feel == f, { onPick(if (feel == f) Feel.UNSET else f) }, Modifier.weight(1f))
            }
        }
        val text = when {
            feel == Feel.LOW -> "Сегодня полегче: в силовой вдвое меньше подходов и вес на 10\u00A0% легче, бег только лёгкий."
            feel == Feel.UNSET && tired -> "Последние дни были тяжёлыми. Если сил нет или сон был плохой, выбери «Так себе»."
            else -> null
        }
        if (text != null) Text(text, style = T.secondary(15.sp))
    }
}

@Composable
private fun SickCard(today: LocalDate, onTrainAnyway: () -> Unit, onPause: () -> Unit) {
    FCard {
        Text("Сегодня выздоравливаем", style = T.title(22.sp))
        Text(
            "С температурой, ломотой или кашлем не тренируйся. Если это на несколько дней, поставь паузу, и пропусков не будет.",
            style = T.secondary(14.sp),
        )
        PrimaryButton(
            "Поставить паузу до ${shortDate(today.plusDays(SICK_PAUSE_DAYS - 1L))}", onPause, Modifier.fillMaxWidth(),
        )
        GhostButton("Всё равно тренироваться", onTrainAnyway, Modifier.fillMaxWidth())
    }
}

/** Back from being sick: what the first sessions are, and the way back if it was nothing after all. */
@Composable
private fun AfterSickNote(text: String, onNotSick: () -> Unit) {
    Banner(text, F.c.warn)
    GhostButton("Снять отметку «Болею»", onNotSick, Modifier.fillMaxWidth())
}

@Composable
private fun PauseCard(until: LocalDate, restarts: Boolean, onNotSick: (() -> Unit)?, onBack: () -> Unit) {
    FCard {
        Text("Пауза до ${shortDate(until)}", style = T.title(22.sp))
        Text(
            "Эти дни не станут пропусками. После паузы первые силовые будут легче, а пробежки короче и спокойнее." +
                if (restarts) " Цикл начнётся заново." else "",
            style = T.secondary(14.sp),
        )
        GhostButton("Вернуться сегодня", onBack, Modifier.fillMaxWidth())
        // A pause from «Болею» that turned out to be nothing: its days are ordinary skipped days.
        if (onNotSick != null) GhostButton("Снять отметку «Болею»", onNotSick, Modifier.fillMaxWidth())
    }
}

/** The goal race: the days to it and what they hold, the day before what to do, on its day the start. */
@Composable
private fun RaceCard(goal: forma.core.model.RunGoal, today: LocalDate, raceDone: Boolean, runToday: Boolean, onStart: () -> Unit) {
    val day = goal.date ?: return
    val date = LocalDate.ofEpochDay(day)
    val days = day - today.toEpochDay()
    if (days !in 0..21) return
    val name = goalDistance(goal.meters)
    FCard(gap = 8.dp) {
        SectionLabel(if (days == 0L) "Забег сегодня" else "Забег", color = F.c.endurance)
        Text(
            when (days) {
                0L -> "$name за ${Ru.clock(goal.seconds)}"
                1L -> "Завтра · $name за ${Ru.clock(goal.seconds)}"
                else -> "Через $days ${Ru.plural(days.toInt(), "день", "дня", "дней")} · ${Ru.date(date)}"
            },
            style = T.title(20.sp),
        )
        Text(
            when {
                days == 0L && raceDone -> "Забег пройден. Два дня отдыхай или бегай совсем легко, потом по плану."
                days == 0L && runToday -> "Сегодняшняя пробежка и есть забег. Начни её в карточке ниже."
                days == 0L -> "Разомнись 12\u00A0минут и сделай 3–4 коротких ускорения. Первую половину беги ровно в темпе цели. После финиша впиши время."
                days == 1L -> "Сегодня 20 минут легко с 4 ускорениями или отдых. Поужинай как обычно и ляг пораньше. Завтра позавтракай за 2–3 часа до старта."
                days <= 7 -> "Неделя забега: пробежки короче. За 3–5 дней до старта короткая тренировка в темпе цели, потом только легко. Тренировка ног за 3 дня до забега будет полегче."
                days <= 14 -> "До забега тренировки легче, тяжёлые пробежки не усложняются."
                else -> "Контрольного до забега не будет: сам забег и есть проверка. С ${Ru.date(date.minusDays(14))} тренировки станут легче."
            },
            style = T.secondary(14.sp),
        )
        if (days == 0L && !raceDone && !runToday) PrimaryButton("К старту", onStart, Modifier.fillMaxWidth())
    }
}


/**
 * After the first week of the gym (three sessions done): «Мои упражнения» offered once — the exercises are known by now,
 * so liking some means something. Gone once picks are made or «Не сейчас» is pressed.
 */
@Composable
private fun PicksInvite() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    val me by repo.store.profile.collectAsState(initial = null)
    val lifts by produceState(0, settings) { value = repo.db.workouts().allDone().count { it.kind == forma.app.data.Kind.LIFT } }
    if (me?.aim?.lifts != true || lifts < 3 || settings.likes.isNotEmpty() || settings.dislikes.isNotEmpty() || PICKS_SEEN in settings.hintsSeen) return
    FCard(gap = 8.dp) {
        SectionLabel("Мои упражнения")
        Text("Подбери упражнения под себя", style = T.body(16.sp, FontWeight.SemiBold))
        Text(
            "Отметь, что нравится и что не хочешь делать.",
            style = T.secondary(14.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Выбрать", { nav.push(Screen.MyExercises) }, Modifier.weight(1f))
            GhostButton("Не сейчас", { scope.launch { repo.updateSettings { it.copy(hintsSeen = it.hintsSeen + PICKS_SEEN) } } }, Modifier.weight(1f), height = 54.dp)
        }
    }
}

private const val PICKS_SEEN = "my_exercises_card"

/**
 * Runs saved on another lap length than the one set now (the setting put right after them): offered to count them
 * again on it, once — put aside, it is not asked again for these two lengths.
 */
@Composable
private fun RecountCard() {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    val me by repo.store.profile.collectAsState(initial = null)
    val lap = me?.lapMeters ?: return
    // The loop GPS measured is asked first: counting runs again onto a setting about to change would be undone at once.
    if (settings.loopSeen?.set == lap) return
    var tick by remember { mutableStateOf(0) }
    val other by produceState<Pair<Int, Int>?>(null, lap, tick) { value = repo.runsOnOtherLap() }
    val (n, old) = other ?: return
    val key = "lap_recount_${old}_$lap"
    if (key in settings.hintsSeen) return
    FCard(gap = 8.dp) {
        SectionLabel("Длина круга")
        Text("Пересчитать прошлые пробежки на $lap м?", style = T.body(16.sp, FontWeight.SemiBold))
        Text(
            (if (n == 1) "Сохранённая пробежка на стадионе посчитана" else "Сохранённые пробежки на стадионе ($n) посчитаны") +
                " по кругу $old\u00A0м. Дистанция и темп в истории исправятся.",
            style = T.secondary(14.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Пересчитать", { scope.launch { repo.recountLaps(old); tick++ } }, Modifier.weight(1f))
            GhostButton("Не надо", { scope.launch { repo.updateSettings { it.copy(hintsSeen = it.hintsSeen + key) } } }, Modifier.weight(1f), height = 54.dp)
        }
    }
}

/**
 * The stadium loop GPS measured clearly shorter than the lap length set (Denis: ≈205 m against 230): every lap time of
 * the plan is off by as much. Asked here until it is set or put aside; runs are read on the loop measured meanwhile.
 */
@Composable
private fun LoopCard() {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    val me by repo.store.profile.collectAsState(initial = null)
    val seen = settings.loopSeen ?: return
    if (me?.lapMeters != seen.set) return
    FCard(gap = 8.dp) {
        SectionLabel("Длина круга")
        Text("По GPS круг около ${seen.meters}\u00A0м", style = T.body(16.sp, FontWeight.SemiBold))
        Text(
            "В настройках ${seen.set}\u00A0м, поэтому цели круга и темп неточные. " +
                "Если бегаешь там же, поставь новую длину, и всё пересчитается.",
            style = T.secondary(14.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Поставить ${seen.meters}\u00A0м", { scope.launch { repo.setLapMeters(seen.meters) } }, Modifier.weight(1f))
            GhostButton("Оставить ${seen.set}\u00A0м", { scope.launch { repo.keepLapLength() } }, Modifier.weight(1f), height = 54.dp)
        }
    }
}

/** The day in plain words by freshness (the minimal look); without a freshness yet, the first weeks. */
fun moodWords(zone: forma.core.load.LoadStory.Zone?): String = when (zone) {
    // The first weeks: too few sessions to say how fresh.
    null -> "Только начинаем, первые недели спокойно"
    // The zone's own name: a fact that holds on a rest day and a pause too, not an order to go all out.
    forma.core.load.LoadStory.Zone.FRESH -> "Силы есть"
    forma.core.load.LoadStory.Zone.BALANCE -> "Обычный день, всё по плану"
    forma.core.load.LoadStory.Zone.BUILDING -> "Неделя тяжёлая, всё по плану"
    forma.core.load.LoadStory.Zone.REST -> "Накопилась усталость"
    forma.core.load.LoadStory.Zone.DETRAINING -> "Был перерыв, начни спокойно"
}
