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
import forma.app.ui.components.NumText
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.app.ui.theme.titleText
import forma.app.ui.theme.labelText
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
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (F.type.mega) labelText(dateLine(today)) else dateLine(today), style = if (F.type.mega) T.label().copy(color = F.c.text) else T.secondary(13.sp))
                FitTitle(titleText("Сегодня"), style = T.screenTitle())
            }
            // The same count as on «План» (22 December: «Неделя 11» here, «Неделя 2 из 4» there).
            Text(labelText(weekLabel(p, today)), style = T.label())
        }
        if (F.type.mega) {
            // Minimal: how the day looks in plain words under a heavy rule, in place of the three figures.
            val planned = planWeek.sumOf { it.planned.size }
            val doneCount = planWeek.sumOf { d -> d.planned.count { d.isDone(it) } }
            val zone = form?.let { forma.core.load.LoadStory.zone(it, restLine) }
            Column(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Нагрузка и свежесть") { progressTabRequest = 2; nav.tab(Screen.Progress) },
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(F.c.text))
                Spacer(Modifier.height(8.dp))
                // Once the person has said «Так себе» or «Болею», that answer and its card speak for the day (23 November:
                // «можно в полную» stood over «Сегодня полегче»).
                if (feel != Feel.LOW && feel != Feel.SICK) Text(moodWords(zone), style = T.body(20.sp, FontWeight.ExtraBold))
                if (planned > 0) Text("$doneCount из $planned ${Ru.plural(planned, "тренировки", "тренировок", "тренировок")} на этой неделе", style = T.secondary(13.sp))
            }
        }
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

        WeekStrip(week.withMoved(moved), today, p.createdEpochDay)

        // The goal race ahead: how far, what the days before it hold; on its day the start.
        me?.runGoal?.takeIf { it.date != null }?.let { g ->
            val raceDone = todayItem?.done?.any { it.kind == forma.app.data.Kind.RUN && it.templateId == forma.core.run.RunType.TEST.name } == true
            // A run planned today becomes the race (its card starts it); on a day without one the race card does.
            val runToday = todayItem?.planned.orEmpty().any { it.isRun }
            RaceCard(g, today, raceDone, runToday) { scope.launch { nav.push(Screen.RunSetup(repo.runFor(SessionKind.RUN_QUALITY, today), SessionKind.RUN_QUALITY)) } }
        }

        val m = moved
        // The hard run moved off today on the missed «Низ» card: today is without it (run the day after, counted for today).
        val todays = todayItem?.planned.orEmpty().let { l -> if (m?.from == today.toEpochDay()) l - PlannedSession(SessionKind.RUN_QUALITY) else l }
        val extra = todayItem?.offPlan.orEmpty()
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
                NextPlannedCard(today)
            }
            // A free day the moved hard run went to: its card above is the day, not a rest day.
            todays.isEmpty() && m?.to == today.toEpochDay() -> afterSick?.let { AfterSickNote(it) { askNotSick = true } }
            todays.isEmpty() -> {
                afterSick?.let { AfterSickNote(it) { askNotSick = true } }
                RestCard(
                    week, today, p, catchUp,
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
                if (feel != Feel.SICK) (order?.ordered(todays) ?: todays).forEach { s ->
                    val light = feel == Feel.LOW
                    if (s.kind == SessionKind.LIFT) {
                        LiftCard(s, p, today, todayItem?.doneFor(s), light, sick, ahead = todayItem?.doneLaterFor(s), open = openHere && sameLift(a!!, s.templateId!!, today)) {
                            scope.launch {
                                startLift(s.templateId!!, light)
                            }
                        }
                    } else {
                        RunCard(s, today, todayItem?.doneFor(s), light, sick, ahead = todayItem?.doneLaterFor(s)) { w -> nav.push(Screen.RunSetup(w, s.kind)) }
                    }
                }
                extra.forEach { w -> OffPlanCard(w, todayItem?.catchUps?.get(w.id)) }
                // All of today done: what comes next and how to run it.
                if (feel != Feel.SICK && todays.all { todayItem?.isDone(it) == true }) NextPlannedCard(today)
            }
        }
        LoopCard()
        RecountCard()
        PicksInvite()
        // The same window as «Прогресс» opens on: eight weeks, the change since the week before them — or since the first
        // week of a shorter history, said with its date as there.
        val window = today.minusWeeks(8).toEpochDay()
        val index = remember(rows, bw, today) { Stats.indexSince(Stats.strengthIndex(rows, bw), window) }
        val strength = index.takeIf { it.size >= 2 }?.last()?.value
        val strengthSince = when {
            strength == null && rows.isNotEmpty() && rows.maxOf { it.epochDay } <= window -> "перерыв"
            strength == null -> "после 2 недель"
            index.first().epochDay > window -> "с ${shortDate(java.time.LocalDate.ofEpochDay(index.first().epochDay))}"
            else -> "за 8 недель"
        }
        fun toProgress(tab: Int) {
            progressTabRequest = tab
            nav.tab(Screen.Progress)
        }
        if (!F.type.mega) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val zone = form?.let { forma.core.load.LoadStory.zone(it, restLine) }
            StatTile(
                "Свежесть", form?.let { forma.core.text.Ru.pct(it) } ?: "—",
                when (zone) {
                    null -> if (loads.isEmpty()) "нет данных" else "копим данные"
                    forma.core.load.LoadStory.Zone.REST -> "нужен отдых"
                    forma.core.load.LoadStory.Zone.BUILDING -> "неделя тяжёлая"
                    forma.core.load.LoadStory.Zone.BALANCE -> "как обычно"
                    forma.core.load.LoadStory.Zone.FRESH -> "силы есть"
                    forma.core.load.LoadStory.Zone.DETRAINING -> "долгий отдых"
                },
                zoneColor(zone), Modifier.weight(1f).clickable(onClickLabel = "Нагрузка и свежесть") { toProgress(2) },
            )
            // Without the gym or without running in the aim, the week's sessions in place of an empty tile.
            val aim = me?.aim
            val planned = planWeek.sumOf { it.planned.size }
            val doneCount = planWeek.sumOf { d -> d.planned.count { d.isDone(it) } }
            val extras = planWeek.sumOf { d -> d.offPlan.count { it.id !in d.catchUps } }
            @Composable fun weekTile() = StatTile(
                "Неделя", "$doneCount/$planned", if (extras > 0) "+$extras вне плана" else "сделано", F.c.text,
                Modifier.weight(1f).clickable(onClickLabel = "План недели") { nav.tab(Screen.Plan) },
            )
            if (aim?.lifts == false) weekTile()
            else StatTile(
                "Сила", strength?.let { Ru.pct(it) } ?: "—", strengthSince,
                F.c.strength, Modifier.weight(1f).clickable(onClickLabel = "Прогресс силы") { toProgress(0) },
            )
            // The time over the goal's distance (5 km without one), as «Прогресс» gives it: from a trial, or the estimate
            // before any is counted (said with «≈»); a break taken into account. A time, not the fitness number behind it.
            val rs = runState?.let { forma.core.run.RunPlan.current(it, runGoal, today.toEpochDay()) }
            val approx = rs?.estimated == true
            val dist = runGoal?.meters ?: 5000
            val forecast = rs?.fitness?.let { Vdot.predictSeconds(it, dist.toDouble()) }
            if (aim?.runs == false) weekTile()
            else StatTile(
                if (forecast != null) "Бег · " + (if (dist <= 3000) "$dist м" else goalDistance(dist)) else "Бег",
                when {
                    forecast != null -> (if (approx) "≈ " else "") + Ru.clock(forecast.roundToInt())
                    rs != null && !rs.canRunContinuously -> "${rs.walkStage / 3 + 1}/9"
                    else -> "—"
                },
                when {
                    forecast != null && runGoal != null -> goalGap(forecast, runGoal.seconds)
                    forecast != null -> "прогноз"
                    rs != null && !rs.canRunContinuously -> "неделя бега с ходьбой"
                    else -> trialOn?.let { "контрольный ${soonDay(it, today)}" } ?: "после первых пробежек"
                },
                F.c.endurance, Modifier.weight(1f).clickable(onClickLabel = "Прогресс бега") { toProgress(1) },
            )
        }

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

/** A hollow dot: a session that was planned and not done. */
@Composable
private fun Ring(color: Color, size: androidx.compose.ui.unit.Dp = 6.dp) {
    Box(Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).border(1.5.dp, color, androidx.compose.foundation.shape.CircleShape))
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
private fun WeekStrip(week: List<DayItem>, today: LocalDate, since: Long?) {
    val nav = LocalNav.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        week.forEach { d ->
            val isToday = d.date == today
            val past = d.date.isBefore(today) && (since == null || d.date.toEpochDay() >= since)
            val shape = RoundedCornerShape(if (F.shape.pill) 14.dp else F.shape.radiusSmall)
            val doneAll = d.planned.isNotEmpty() && d.planned.all { d.isDone(it) }
            val trained = d.planned.isNotEmpty() || d.offPlan.isNotEmpty()
            // A tap opens the day in full: the session as it will be, what it is for, why on this day.
            Column(
                Modifier.weight(1f).clip(shape).clickable(onClickLabel = "Подробнее о дне") { nav.push(Screen.Day(d.date.toEpochDay())) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(labelText(dayShort(d.date.dayOfWeek)), style = T.label().copy(color = if (isToday) F.c.accent else F.c.text3))
                var m = Modifier.fillMaxWidth().height(56.dp).clip(shape)
                m = when {
                    isToday -> m.background(F.c.accent)
                    // Minimal: no boxes, the day's figure and marks alone.
                    F.shape.flat -> m
                    trained -> m.background(F.c.surface).border(if (F.shape.border > 0.dp) F.shape.border else 1.dp, F.c.line, shape)
                    else -> m.border(if (F.shape.border > 0.dp) F.shape.border else 1.dp, F.c.line, shape)
                }
                Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    NumText(
                        d.date.dayOfMonth.toString(),
                        style = T.number(16.sp).copy(color = if (isToday) F.c.onAccent else if (!trained) F.c.text3 else F.c.text),
                    )
                    val state = dayState(d, today, since)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp).height(12.dp).semantics { contentDescription = state },
                    ) {
                        val runColor = if (isToday) F.c.onAccent.copy(alpha = 0.5f) else F.c.endurance
                        val liftColor = if (isToday) F.c.onAccent else F.c.strength
                        fun kindColor(run: Boolean) = if (run) runColor else liftColor
                        when {
                            d.paused -> if (d.offPlan.isEmpty()) Text("—", style = T.secondary(12.sp))
                            doneAll -> Icon(Ic.check, null, tint = if (isToday) F.c.onAccent else F.c.good, modifier = Modifier.size(12.dp))
                            else -> d.planned.forEach { s ->
                                when {
                                    d.isDone(s) -> Icon(Ic.check, null, tint = if (isToday) F.c.onAccent else F.c.good, modifier = Modifier.size(10.dp))
                                    // Missed: a hollow red dot, never like one still ahead.
                                    past -> Ring(F.c.bad)
                                    else -> Dot(kindColor(s.isRun))
                                }
                            }
                        }
                        // Done beyond the plan of the day (caught up, extra, on a pause day): a tick in the colour of its kind.
                        d.offPlan.forEach { w ->
                            Icon(Ic.check, null, tint = kindColor(w.kind == forma.app.data.Kind.RUN), modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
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
    FCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.dumbbell, null, tint = F.c.strength, modifier = Modifier.size(18.dp))
            Text(labelText("  Силовая"), style = T.label().copy(color = F.c.strength), modifier = Modifier.weight(1f))
            if (minutes != null) NumText(if (done) "$minutes мин" else "~$minutes мин", style = T.number(13.sp, FontWeight.Medium).copy(color = F.c.text2))
        }
        FitTitle(titleText(t?.title ?: "Силовая"), style = T.title(if (F.type.mega) 34.sp else 26.sp))
        if (doneAs != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Ic.check, null, tint = F.c.good, modifier = Modifier.size(18.dp))
                Text(
                    if (doneAs.templateId != s.templateId) "Сделано: ${doneAs.title}" else "Сделано",
                    style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.good),
                )
            }
            DoneLiftDetails(doneAs, max = 3)
            return@FCard
        }
        if (ahead != null) {
            DoneAhead(ahead, s.templateId?.let { it != ahead.templateId } == true)
            GhostButton("Всё равно сделать сегодня", onStart, Modifier.fillMaxWidth())
            return@FCard
        }
        val items = plan?.items.orEmpty()
        Column {
            items.take(3).forEach { item ->
                forma.app.ui.components.Hairline()
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name, style = T.body(15.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f).padding(end = 10.dp), maxLines = 2)
                    NumText(prescriptionShort(item.prescription.sets, item.prescription.reps, item.prescription.weight, item.slot.exerciseId), style = T.number(14.sp, FontWeight.Bold))
                }
            }
            if (items.size > 3) {
                forma.app.ui.components.Hairline()
                Text("+ ещё ${items.size - 3} ${Ru.plural(items.size - 3, "упражнение", "упражнения", "упражнений")}", style = T.secondary(13.sp), modifier = Modifier.padding(top = 10.dp))
            }
        }
        val calib = items.count { it.prescription.calibrate }
        val gentle = items.any { it.prescription.calibrate && it.prescription.rir >= 3 }
        if (calib > 0) Text(
            if (gentle && items.none { it.prescription.weight != null }) "Сегодня подбираем веса, по два подхода. Стоп, когда можешь ещё\u00A03. " +
                "Перед началом 5–10\u00A0минут на дорожке или велосипеде."
            else "Есть новые упражнения. Вес для них подберём по первому подходу.",
            style = T.secondary(13.sp),
        )
        PrimaryButton(
            if (open) "Продолжить тренировку" else if (light) "Начать лёгкую тренировку" else "Начать тренировку", onStart, Modifier.fillMaxWidth(),
            color = if (F.type.mega) F.c.accent else F.c.strength, textColor = if (F.type.mega) F.c.onAccent else F.c.onData,
        )
    }
}

/**
 * A session of today done on a day before: «Сделано заранее, в пятницу» (with what was done when it was another
 * workout or run) — it counts for today, as the week shows it.
 */
@Composable
private fun DoneAhead(w: WorkoutEntity, other: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Ic.check, null, tint = F.c.good, modifier = Modifier.size(18.dp))
        Text(
            "Сделано заранее, ${onDayFull(LocalDate.ofEpochDay(w.epochDay).dayOfWeek)}" + if (other) ": ${w.title}" else "",
            style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.good),
        )
    }
    Text("Засчитано за сегодня.", style = T.secondary(13.sp))
}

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
    FCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.run, null, tint = F.c.endurance, modifier = Modifier.size(18.dp))
            Text(labelText("  ${kindLabel(s)}"), style = T.label().copy(color = F.c.endurance), modifier = Modifier.weight(1f))
            NumText("${w.totalSeconds / 60} мин", style = T.number(13.sp, FontWeight.Medium).copy(color = F.c.text2))
        }
        Text(w.title, style = T.title(22.sp))
        // Done ahead on a day before (Saturday's run on Friday): said so, the plan's run still there to do if wanted.
        if (doneAs == null && ahead != null) {
            DoneAhead(ahead, ahead.templateId != w.type.name)
            GhostButton("Всё равно пробежать сегодня", { onStart(w) }, Modifier.fillMaxWidth())
            return@FCard
        }
        // What to run in one line, the lap time in it; the plan's note a tap away (23 November: a twelve-line note pushed
        // «Начать» below the screen).
        if (!other) {
            forma.app.ui.RunHow.short(w).takeIf { it.isNotEmpty() }?.let { Text(it, style = T.body(16.sp, FontWeight.SemiBold)) }
            if (w.note.isNotEmpty()) {
                forma.app.ui.components.Fold("Как бежать") { Text(w.note, style = T.body(15.sp)) }
            }
        }
        if (doneAs != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Ic.check, null, tint = F.c.good, modifier = Modifier.size(18.dp))
                Text(if (other) "Сделано: ${doneAs.title}" else "Сделано", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.good))
            }
            if (other && s.kind == SessionKind.RUN_QUALITY) {
                Text("«${w.title}» будет в следующий тяжёлый день.", style = T.secondary(13.sp))
            }
            DoneRunDetails(doneAs)
        } else {
            PrimaryButton("Начать пробежку", { onStart(w) }, Modifier.fillMaxWidth(), color = F.c.endurance, textColor = F.c.onData, icon = Ic.play)
        }
    }
}

@Composable
private fun RestCard(
    week: List<DayItem>, today: LocalDate, program: Program, catchUp: CatchUp.Suggestion?,
    onCatchUp: (PlannedSession) -> Unit,
    onLegsChoice: (PlannedSession, Boolean) -> Unit,
) {
    val next = week.firstOrNull { it.date.isAfter(today) && it.planned.isNotEmpty() }
    if (catchUp != null && catchUp.beforeHard) {
        val s = catchUp.session
        FCard(outline = F.c.strength) {
            SectionLabel("Пропущено", color = F.c.strength)
            Text(sessionTitle(s, program), style = T.title(22.sp))
            LegsOwedChoice(catchUp, sessionTitle(s, program), today) { move -> onLegsChoice(s, move) }
        }
    } else if (catchUp != null) {
        val s = catchUp.session
        FCard(outline = if (s.isRun) F.c.endurance else F.c.strength) {
            SectionLabel("Пропущено", color = if (s.isRun) F.c.endurance else F.c.strength)
            Text(sessionTitle(s, program), style = T.title(22.sp))
            Text(
                if (catchUp.easy) {
                    "Было в плане на ${DAY_ACCUSATIVE[catchUp.plannedOn - 1]}. Сегодня можно только лёгким бегом."
                } else {
                    "Было в плане на ${DAY_ACCUSATIVE[catchUp.plannedOn - 1]}. Завтрашнему плану не помешает."
                },
                style = T.secondary(14.sp),
            )
            PrimaryButton(
                if (catchUp.easy) "Лёгкий бег сегодня" else "Сделать сегодня",
                { onCatchUp(if (catchUp.easy) PlannedSession(SessionKind.RUN_EASY) else s) }, Modifier.fillMaxWidth(),
                color = if (s.isRun) F.c.endurance else F.c.strength, textColor = F.c.onData,
            )
        }
    }
    // Said once: training off the plan is the screen's own row below (23 November: «Пробежка» and «Силовая» here, «Свободный
    // бег» and «Другая силовая» under it, the same two things twice).
    FCard {
        Text("Сегодня отдых", style = T.title(22.sp))
        if (next == null) Text("На этой неделе тренировок больше нет.", style = T.secondary(14.sp))
    }
    NextPlannedCard(today)
}

/** The easy run the coach put on today: [minutes] (0 — the plan's easy length). */
@Composable
private fun CoachRunCard(minutes: Int, onStart: () -> Unit) {
    FCard(outline = F.c.endurance) {
        SectionLabel("От тренера", color = F.c.endurance)
        Text(if (minutes > 0) "Лёгкий бег · $minutes мин" else "Лёгкий бег", style = T.title(22.sp))
        Text("Вне плана, по твоей просьбе. Спокойно, чтобы получалось болтать, без ускорений.", style = T.secondary(14.sp))
        PrimaryButton("Начать", onStart, Modifier.fillMaxWidth(), color = F.c.endurance, textColor = F.c.onData)
    }
}

/**
 * The pick on the card of a missed leg session [c] owed before tomorrow's hard run ([CatchUp.Suggestion.beforeHard]),
 * [today] a free day: the session today with that run easy, or with it run hard the day after ([CatchUp.Suggestion.moveOk]);
 * [onPick] (move) applies the pick and starts the session. Research D1, approved by Denis on 25 November: a Saturday «Низ»
 * missed never came back on Sunday, Monday's hard run stood in the way.
 */
@Composable
internal fun LegsOwedChoice(c: CatchUp.Suggestion, title: String, today: LocalDate, onPick: (move: Boolean) -> Unit) {
    val tomorrow = onDayFull(today.plusDays(1).dayOfWeek)
    val after = onDayFull(today.plusDays(2).dayOfWeek)
    val days = c.legsDaysAgo ?: CatchUp.LEGS_OWED
    Text(
        "$days\u00A0${Ru.plural(days, "день", "дня", "дней")} без тренировки ног. Сделай «$title» сегодня, тогда $tomorrow бег только лёгкий" +
            (if (c.moveOk) ", а тяжёлый можно $after" else "") + ".",
        style = T.secondary(14.sp),
    )
    PrimaryButton("Лёгкий бег $tomorrow", { onPick(false) }, Modifier.fillMaxWidth(), color = F.c.strength, textColor = F.c.onData)
    if (c.moveOk) PrimaryButton("Тяжёлый бег $after", { onPick(true) }, Modifier.fillMaxWidth(), color = F.c.strength, textColor = F.c.onData)
}

/**
 * The hard run moved a day later on the missed «Низ» card ([forma.app.data.TrainingRepository.movedRun]). On its own day ([away]):
 * where it went ([other]), counted for this day. On the new day: the run, counted for its own day ([other]), before the
 * gym when the day has one ([gym]). [onClick]: on its own day takes it back, on the new one starts it; null — no button
 * (the day screen of another day).
 */
@Composable
internal fun MovedRunCard(other: LocalDate, away: Boolean, isToday: Boolean, gym: Boolean, onClick: (() -> Unit)?) {
    FCard(outline = F.c.endurance) {
        SectionLabel("Перенесено", color = F.c.endurance)
        Text(if (away) "Тяжёлый бег ${onDayFull(other.dayOfWeek)}" else "Тяжёлый бег", style = T.title(22.sp))
        val own = "за " + onDayFull(other.dayOfWeek).substringAfter(' ')
        Text(
            when {
                away -> "Засчитается за ${if (isToday) "сегодня" else "этот день"}."
                gym -> "Перед залом, засчитается $own."
                else -> "Засчитается $own."
            },
            style = T.secondary(14.sp),
        )
        if (onClick != null) {
            if (away) GhostButton("Бежать сегодня", onClick, Modifier.fillMaxWidth())
            else PrimaryButton("Начать пробежку", onClick, Modifier.fillMaxWidth(), color = F.c.endurance, textColor = F.c.onData, icon = Ic.play)
        }
    }
}

/** A run the coach made for today at the person's wish ([forma.app.data.CoachRun]). */
@Composable
private fun CoachOwnRunCard(w: forma.core.run.RunWorkout, replaces: Boolean, onStart: () -> Unit) {
    FCard(outline = F.c.endurance) {
        SectionLabel("От тренера", color = F.c.endurance)
        Text(w.title.substringAfter(" · "), style = T.title(22.sp))
        Text(
            (if (replaces) "Вместо сегодняшней пробежки по плану, по твоей просьбе." else "Вне плана, по твоей просьбе.") + " Сам план не изменится.",
            style = T.secondary(14.sp),
        )
        PrimaryButton("Начать", onStart, Modifier.fillMaxWidth(), color = F.c.endurance, textColor = F.c.onData)
    }
}

/** "на понедельник", "на среду": day names after «на». */
private val DAY_ACCUSATIVE = listOf("понедельник", "вторник", "среду", "четверг", "пятницу", "субботу", "воскресенье")

@Composable
private fun FeelRow(feel: Feel, tired: Boolean, onPick: (Feel) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Как ты сегодня?", style = T.body(15.sp, FontWeight.Bold))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Feel.GOOD to "Хорошо", Feel.LOW to "Так себе", Feel.SICK to "Болею").forEach { (f, label) ->
                forma.app.ui.components.Chip(label, feel == f, { onPick(if (feel == f) Feel.UNSET else f) }, Modifier.weight(1f))
            }
        }
        val text = when {
            feel == Feel.LOW -> "Сегодня полегче: в силовой вдвое меньше подходов и вес на 10\u00A0% легче, бег только лёгкий."
            feel == Feel.UNSET && tired -> "Последние дни были тяжёлыми. Если сил нет или сон был плохой, выбери «Так себе»."
            else -> null
        }
        if (text != null) Text(text, style = T.secondary(13.sp))
    }
}

@Composable
private fun SickCard(today: LocalDate, onTrainAnyway: () -> Unit, onPause: () -> Unit) {
    FCard {
        SectionLabel("Отдых")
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
        SectionLabel("Пауза")
        Text("Отдыхаем до ${shortDate(until)}", style = T.title(22.sp))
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
