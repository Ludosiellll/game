package forma.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.AppJson
import forma.app.data.Kind
import forma.app.data.LiftSummary
import forma.app.data.RunEntity
import forma.app.data.RunSummary
import forma.app.data.SetEntity
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.Texts
import forma.app.ui.components.NameValue
import forma.app.ui.components.FCard
import forma.app.ui.components.GhostButton
import forma.app.ui.components.Hairline
import forma.app.ui.components.Section
import forma.app.ui.components.StatTile
import forma.app.ui.components.TopBar
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.core.model.Catalog
import forma.core.text.Ru
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Which workouts the history shows. */
enum class HistoryFilter(val label: String) { ALL("Все"), GYM("Зал"), RUN("Бег"), TRIALS("Контрольные") }

/** A trial: a test run, or one whose outcome is a trial time. */
fun isTrial(w: forma.app.data.WorkoutEntity): Boolean = w.kind == Kind.RUN && (
    w.templateId == forma.core.run.RunType.TEST.name ||
        w.summaryJson?.let { runCatching { AppJson.decodeFromString(RunSummary.serializer(), it) }.getOrNull() }
            ?.outcomes?.any { it is forma.core.run.RunOutcome.TestTime } == true
    )

/** A gym session with a record of any exercise in it. */
fun hasRecord(w: forma.app.data.WorkoutEntity): Boolean = w.kind == Kind.LIFT &&
    w.summaryJson?.let { runCatching { AppJson.decodeFromString(LiftSummary.serializer(), it) }.getOrNull() }?.reports?.any { it.record } == true

/**
 * What a workout of the list is remembered by: for the gym the best set of its record, or of its first exercise («Жим
 * штанги лёжа» to «85 кг × 7»); for a trial its result; for a run the distance and the lap (or the pace a kilometre).
 * Null when there is nothing to say. No load: «нагрузка 360» in every row said nothing on its own.
 */
internal fun historyFact(w: forma.app.data.WorkoutEntity, sets: List<SetEntity>, run: RunEntity?): Pair<String?, String>? {
    if (w.kind == Kind.LIFT) {
        val record = w.summaryJson?.let { runCatching { AppJson.decodeFromString(LiftSummary.serializer(), it) }.getOrNull() }?.reports?.firstOrNull { it.record }?.exerciseId
        val id = record?.takeIf { r -> sets.any { it.exerciseId == r } } ?: sets.minByOrNull { it.position }?.exerciseId ?: return null
        val ex = Catalog.find(id) ?: return null
        val best = sets.filter { it.exerciseId == id }.maxWithOrNull(compareBy({ it.weight }, { it.reps })) ?: return null
        return ex.name to Ru.glue(Texts.weightReps(ex, best.weight, best.reps))
    }
    val r = run ?: return null
    w.summaryJson?.let { runCatching { AppJson.decodeFromString(RunSummary.serializer(), it) }.getOrNull() }
        ?.outcomes?.firstNotNullOfOrNull { it as? forma.core.run.RunOutcome.TestTime }?.let { return null to "${it.meters}\u00A0м за ${Ru.clock(it.seconds)}" }
    val plan = runCatching { AppJson.decodeFromString(forma.core.run.RunWorkout.serializer(), r.planJson) }.getOrNull()
    val lapM = plan?.lapMeters
    val reps = (plan?.reps ?: 0) > 0 && r.workPace != null
    val pace = if (reps) r.workPace else r.avgPace
    val how = pace?.let { if (lapM != null) "круг\u00A0${Ru.nobreak(Ru.lap(forma.core.run.Track.lapSec(it, lapM)))}" else "${Ru.pace(it)}\u00A0мин/км" }
    // A session of reps by its laps: the whole distance holds the warm-up and the rests.
    return listOfNotNull(r.distanceM?.takeIf { !reps && it > 0 }?.let { Ru.nobreak(Ru.distance(it)) }, how).takeIf { it.isNotEmpty() }?.let { null to it.joinToString(", ").replaceFirstChar { c -> c.uppercase() } }
}

/** A workout of the list: its day (in place of an icon that only told the gym from a run), what it was and its best. */
@Composable
private fun HistoryRow(program: forma.core.plan.Program?, w: forma.app.data.WorkoutEntity, sets: List<SetEntity>, run: RunEntity?, onClick: () -> Unit) {
    val date = LocalDate.ofEpochDay(w.epochDay)
    val fact = remember(w, sets, run) { historyFact(w, sets, run) }
    val record = remember(w) { hasRecord(w) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Открыть", onClick = onClick).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.width(36.dp)) {
            Text("${date.dayOfMonth}", style = T.number(19.sp, FontWeight.ExtraBold))
            Text(DAY_SHORT[date.dayOfWeek.value - 1].lowercase(), style = T.secondary(13.sp))
        }
        val lift = w.kind == Kind.LIFT
        val line = if (lift) forma.app.ui.components.gymLine(program, w.templateId) else forma.app.ui.components.runLine()
        forma.app.ui.components.LineBadge(if (lift) forma.app.ui.components.lineLetter(w.title) else null, line.fill, line.ink)
        // Of a run its kind, and in the second row what it was of; its planned minutes stand at the right as they were run.
        val parts = w.title.split(" · ", limit = 2)
        val of = if (lift) fact?.first else parts.getOrNull(1)?.replace(PLANNED_MINUTES, "")?.takeIf { it.isNotBlank() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NameValue(Modifier.fillMaxWidth(), name = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (lift) forma.app.ui.components.lineName(w.title) else parts[0], style = T.body(16.sp, FontWeight.SemiBold), modifier = Modifier.alignByBaseline())
                    if (record) Text("рекорд", style = T.body(14.sp, FontWeight.SemiBold).copy(color = F.c.good), maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                }
            }) { Text("${(w.durationSec ?: 0) / 60}\u00A0мин", style = T.secondary(14.sp)) }
            if (of != null || fact != null) NameValue(Modifier.fillMaxWidth(), whole = true, name = {
                of?.let { Text(Ru.glue(it), style = T.secondary(14.sp)) }
            }) { fact?.second?.let { Text(it, style = T.body(14.sp, FontWeight.SemiBold)) } }
        }
    }
}

/** «25 мин» or «25 мин + » at the start of an easy run's own words. */
private val PLANNED_MINUTES = Regex("^\\d+[\u00A0 ]мин([\u00A0 ]\\+[\u00A0 ])?")

/** «7 в зале, 7 пробежек»: a month's own count. */
internal fun monthCount(items: List<forma.app.data.WorkoutEntity>): String {
    val gym = items.count { it.kind == Kind.LIFT }
    val runs = items.size - gym
    return listOfNotNull("$gym в зале".takeIf { gym > 0 }, "$runs ${Ru.plural(runs, "пробежка", "пробежки", "пробежек")}".takeIf { runs > 0 }).joinToString(", ")
}

@Composable
fun HistoryScreen() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val all by remember { repo.db.workouts().observeHistory() }.collectAsState(initial = emptyList())
    // The sets and runs of all of them at once: one query each, not one a row.
    val sets by remember { repo.db.sets().observeAllDone().map { l -> l.groupBy { it.workoutId } } }.collectAsState(initial = emptyMap())
    val runs by remember { repo.db.runs().observeAll().map { l -> l.associateBy { it.workoutId } } }.collectAsState(initial = emptyMap())
    val program by repo.store.program.collectAsState(initial = null)
    val thisYear = forma.app.ui.rememberToday(repo).year
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    val list = remember(all, filter) {
        when (filter) {
            HistoryFilter.ALL -> all
            HistoryFilter.GYM -> all.filter { it.kind == Kind.LIFT }
            HistoryFilter.RUN -> all.filter { it.kind == Kind.RUN }
            HistoryFilter.TRIALS -> all.filter(::isTrial)
        }
    }
    ScrollScreen {
        TopBar("История", "${all.size} ${Ru.plural(all.size, "тренировка", "тренировки", "тренировок")}", onBack = { nav.back() })
        if (all.isEmpty()) Empty("Здесь будут все тренировки и пробежки.")
        else androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryFilter.entries.forEach { f -> forma.app.ui.components.Chip(f.label, filter == f, { filter = f }) }
        }
        if (all.isNotEmpty() && list.isEmpty()) Empty(if (filter == HistoryFilter.TRIALS) "Контрольных забегов ещё не было." else "Таких тренировок ещё не было.")
        list.groupBy { LocalDate.ofEpochDay(it.epochDay).withDayOfMonth(1) }.forEach { (month, items) ->
            val year = if (month.year == thisYear) "" else " ${month.year}"
            Section(MONTH_NAME[month.monthValue - 1] + year, gap = 0.dp, side = monthCount(items)) {
                items.forEachIndexed { i, w ->
                    if (i > 0) Hairline()
                    HistoryRow(program, w, sets[w.id].orEmpty(), runs[w.id]) { nav.push(Screen.HistoryItem(w.id)) }
                }
            }
        }
    }
}

@Composable
fun HistoryItemScreen(workoutId: Long) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val w by remember(workoutId) { repo.db.workouts().observe(workoutId) }.collectAsState(initial = null)
    val sets by produceState<List<SetEntity>>(emptyList(), workoutId) { value = repo.db.sets().forWorkout(workoutId) }
    val run by produceState<RunEntity?>(null, workoutId, w) { value = repo.db.runs().get(workoutId) }
    val profile by repo.store.profile.collectAsState(initial = null)
    var confirm by remember { mutableStateOf(false) }
    // The rating put right: the picker open, and what the plan did about it.
    var rating by remember { mutableStateOf(false) }
    var rated by remember { mutableStateOf<String?>(null) }
    val workout = w ?: return
    ScrollScreen {
        TopBar(workout.title, dateLine(LocalDate.ofEpochDay(workout.epochDay)), onBack = { nav.back() })
        val lift = remember(workout.summaryJson) {
            workout.takeIf { it.kind == Kind.LIFT }?.summaryJson?.let { runCatching { AppJson.decodeFromString(LiftSummary.serializer(), it) }.getOrNull() }
        }
        // «Тяжесть», as «Разбор» calls the rating (23 November: «тяжесть N из 10»); a tap puts it right.
        @Composable fun effort(m: Modifier) = StatTile("Тяжесть", "${workout.rpe ?: "—"}", "из 10", F.c.text, m.clickable(onClickLabel = "Изменить оценку") { rating = true })
        if (workout.kind == Kind.LIFT) {
            // The same three figures as the summary after the session gives, the effort in place of the sets one can count.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Время", "${(workout.durationSec ?: 0) / 60}", "мин", F.c.text, Modifier.weight(1f))
                effort(Modifier.weight(1f))
                StatTile("Поднято", lift?.let { Ru.one(it.volumeKg / 1000) } ?: "—", "тонны", F.c.text, Modifier.weight(1f))
            }
            val plan = remember(workout.planJson) { repo.planOf(workout) }
            // Each exercise once: the sets, what was planned, what it changed (22 December: the list stood here twice).
            val rows = if (sets.isEmpty()) emptyList() else doneRows(sets, plan, lift?.reports.orEmpty())
            val program by repo.store.program.collectAsState(initial = null)
            val line = forma.app.ui.components.gymLine(program, workout.templateId)
            if (rows.isNotEmpty()) Column {
                rows.forEachIndexed { i, row ->
                    val on = line.fill.takeIf { i < rows.lastIndex }
                    val first = row.done.firstOrNull()
                    val ex = Catalog.find(first?.exerciseId ?: row.report?.exerciseId ?: "")
                    val planned = plan?.items?.firstOrNull { it.position == first?.position }?.takeIf { it.exerciseId == first?.exerciseId }
                    forma.app.ui.components.Stop(row.name, row.sets, line.fill, line.ink, above = line.fill.takeIf { i > 0 }, below = on, ticked = true, minHeight = 40.dp)
                    StopWords(on) {
                        if (row.report?.record == true) Text("Рекорд", style = T.body(14.sp, FontWeight.SemiBold).copy(color = F.c.good))
                        reserveLine(row.done.map { it.rir })?.let { Text(it, style = T.secondary(14.sp)) }
                        if (planned != null && ex != null) Text("План: ${Ru.nobreak(Texts.prescription(ex, planned.prescription))}", style = T.secondary(14.sp))
                        row.report?.let { OutcomeLine(Texts.outcome(it.outcome, ex), Texts.tone(it.outcome)) }
                    }
                }
            }
        } else {
            val r = run
            val summary = workout.summaryJson?.let { runCatching { AppJson.decodeFromString(RunSummary.serializer(), it) }.getOrNull() }
            val planned = remember(r?.planJson) {
                r?.let { runCatching { AppJson.decodeFromString(forma.core.run.RunWorkout.serializer(), it.planJson) }.getOrNull() }
            }
            val trial = summary?.outcomes?.any {
                it is forma.core.run.RunOutcome.TestTime || it is forma.core.run.RunOutcome.TestFromPart || it is forma.core.run.RunOutcome.TestStopped
            } == true
            if (r != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Дистанция", r.distanceM?.let { Ru.distance(it) } ?: "—", null, F.c.text, Modifier.weight(1f))
                    StatTile("Время", "${(workout.durationSec ?: 0) / 60}", "мин", F.c.text, Modifier.weight(1f))
                    // A session of reps: their own pace. The whole run's, warm-up and rests in it, reads as a failed one
                    // (23 November: 5:43 under «Темповый бег» for reps at 4:58).
                    val reps = planned?.takeIf {
                        it.type == forma.core.run.RunType.GOAL_PACE || it.type == forma.core.run.RunType.INTERVALS || it.type == forma.core.run.RunType.TEMPO
                    }?.reps ?: 0
                    if (reps > 0) StatTile(repsLabel(reps), r.workPace?.let { Ru.pace(it) } ?: "—", "мин/км", F.c.text, Modifier.weight(1f))
                    else StatTile("Темп", r.avgPace?.let { Ru.pace(it) } ?: "—", "мин/км", F.c.text, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    effort(Modifier.weight(1f))
                    StatTile("Сделано", "${(r.completed * 100).roundToInt()} %", "от плана", F.c.text, Modifier.weight(1f))
                    Box(Modifier.weight(1f))
                }
                // The goal's time by the fitness, only on the run that set it: every run keeps the last trial's, and under
                // an easy run it read as if that run had set it.
                val setIt = summary?.outcomes?.any { it is forma.core.run.RunOutcome.TestTime || it is forma.core.run.RunOutcome.VdotChanged } == true
                if (setIt && r.vdotAfter != null) formLine(r.vdotAfter, profile?.runGoal)?.let { Text(it, style = T.secondary(14.sp)) }
            }
            if (summary?.manual == true) Text("Внесено вручную.", style = T.secondary(14.sp))
            summary?.cadence?.let { Text("Шагов в минуту: $it", style = T.secondary(14.sp)) }
            if (r != null) RunDebrief(workout, r, summary)
            if (summary != null) LapsCard(summary.laps, test = trial)
            if (summary != null && summary.laps.isNotEmpty()) LapsEditor(workout.id, summary.laps, test = trial)
            // On the road: the time of each kilometre, as the voice said it (active time, the tracker's distance).
            val splits = summary?.kmSplits.orEmpty()
            if (summary?.laps.isNullOrEmpty() && splits.size >= 2) KmSplitsCard(splits.map { it.toDouble() })
            if (summary != null && summary.outcomes.isNotEmpty()) {
                Section("Что изменилось в плане", gap = 0.dp) {
                    summary.outcomes.forEachIndexed { i, o ->
                        if (i > 0) Hairline()
                        Text(Texts.run(o, summary.manual, planned), style = T.body(14.sp), modifier = Modifier.padding(vertical = 10.dp))
                    }
                }
            }
        }
        CoachReviewCard(workout.id, workout.title, LocalDate.ofEpochDay(workout.epochDay))
        // The rating put right, at the bottom with the other change to the workout: between the tiles it split them in two
        // (the «Тяжесть» tile opens the same dialog).
        GhostButton("Изменить оценку", { rating = true }, Modifier.fillMaxWidth())
        rated?.let { Text(it, style = T.secondary(13.sp)) }
        GhostButton("Удалить из истории", { confirm = true }, Modifier.fillMaxWidth(), color = F.c.bad)
    }
    if (rating) RatingDialog(workout.rpe, run = workout.kind == Kind.RUN, onDismiss = { rating = false }) { v ->
        rating = false
        scope.launch {
            val again = repo.setRating(workoutId, v)
            rated = when {
                workout.kind == Kind.LIFT -> "Оценка исправлена."
                again -> "Оценка исправлена. Следующие пробежки пересчитаны по ней."
                else -> "Оценка исправлена. План не поменяется: после этой пробежки уже были другие."
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false }, containerColor = F.c.surface,
            title = { Text("Удалить тренировку?", style = T.title(20.sp)) },
            text = { Text("Она пропадёт из истории и графиков. Веса и темпы после неё останутся как есть.", style = T.secondary(14.sp)) },
            confirmButton = { TextButton({ confirm = false; scope.launch { repo.deleteWorkout(workoutId); nav.back() } }) { Text("Удалить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.bad)) } },
            dismissButton = { TextButton({ confirm = false }) { Text("Отмена", style = T.body(15.sp)) } },
        )
    }
}

/** «Оставалось ещё 2, 1, 0»: the reserve said after each set, a dash for a set without an answer; null with none. */
internal fun reserveLine(rir: List<Int?>): String? =
    if (rir.all { it == null }) null else "Оставалось ещё " + rir.joinToString(", ") { r -> r?.let { if (it >= 5) "5+" else "$it" } ?: "–" }

/** "How hard was it" again, 1 to 10, as at the end of the workout. */
@Composable
private fun RatingDialog(now: Int?, run: Boolean, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var v by remember { mutableStateOf(now ?: 0) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = F.c.surface,
        title = { Text("Насколько тяжело было?", style = T.title(20.sp)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..5).forEach { x -> forma.app.ui.components.Chip("$x", v == x, { v = x }, Modifier.weight(1f), minWidth = 0.dp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (6..10).forEach { x -> forma.app.ui.components.Chip("$x", v == x, { v = x }, Modifier.weight(1f), minWidth = 0.dp) }
                }
                Text(
                    (Texts.RPE.firstOrNull { it.first == v }?.second?.let { "$it. " } ?: "") +
                        if (run) "По этой оценке план решает, делать ли следующую пробежку тяжелее." else "",
                    style = T.secondary(14.sp),
                )
            }
        },
        confirmButton = {
            TextButton({ if (v in 1..10 && v != now) onSave(v) else onDismiss() }) {
                Text("Сохранить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Отмена", style = T.body(15.sp)) } },
    )
}

/**
 * The laps of a saved run put right, closed by default (most runs need nothing, and the laps are in «Круги» right
 * above): tap a lap — a press forgotten on the line (one lap of two laps' time) splits into two, a press too many merges
 * two into one, a press late or early gets the lap's time typed by hand. The laps grouped as in «Круги»: each rep's
 * under its name, the rest by their numbers. A rep's lap gets its time only (the reps stay as many); the last run is
 * then decided again on it. The buttons say what each does: no manual above them (23 November: five sentences of it).
 */
@Composable
private fun LapsEditor(workoutId: Long, laps: List<forma.core.run.Lap>, test: Boolean) {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    var shown by androidx.compose.runtime.saveable.rememberSaveable(workoutId) { mutableStateOf(false) }
    var open by remember { mutableStateOf<Int?>(null) }
    Column {
        Hairline()
        forma.app.ui.components.FoldRow("Поправить круги", shown) {
            shown = !shown
            open = null
        }
    }
    if (!shown) return
    val indexed = laps.withIndex().toList()
    val reps = indexed.filter { it.value.rep != null }.groupBy { it.value.rep!! }
    val free = indexed.filter { it.value.rep == null }
    fun repName(rep: Int) = if (test) "Забег" else "Отрезок $rep"
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Нажми на круг, который записался неправильно.", style = T.secondary(13.sp))
        reps.forEach { (rep, group) ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(repName(rep), style = T.body(14.sp, FontWeight.SemiBold))
                LapChips(group, numbered = false) { open = it }
            }
        }
        if (free.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (reps.isNotEmpty()) Text("Между отрезками", style = T.body(14.sp, FontWeight.SemiBold))
                // Outside the reps a lap keeps its number: a warm-up on a short loop has some twenty of them.
                LapChips(free, numbered = true) { open = it }
            }
        }
    }
    val i = open ?: return
    val l = laps.getOrNull(i) ?: return
    // The lap's time by hand: typed as seconds ("83,4") or as on a watch ("1:23,4").
    var typed by remember(i, l.seconds) { mutableStateOf("") }
    val time = parseLapTime(typed)?.takeIf { it >= 5 && it <= 3600 }
    fun save(next: List<forma.core.run.Lap>) {
        open = null
        scope.launch { repo.editRunLaps(workoutId, next) }
    }
    // Which lap: a rep's by its place in the rep («Отрезок 1, круг 2»), any other by its number.
    val name = l.rep?.let { rep ->
        val inRep = laps.count { it.rep == rep }
        if (inRep > 1) "${repName(rep)}, круг ${laps.take(i + 1).count { it.rep == rep }}" else repName(rep)
    } ?: "Круг ${l.number}"
    // On the screen under the laps, not in a dialog: the keyboard for the time has room, and the laps stay in sight.
    FCard(gap = 8.dp) {
        Text("$name: ${Ru.nobreak(Ru.lapTenth(l.seconds))}", style = T.title(20.sp))
        Text("Что было на самом деле?", style = T.secondary(14.sp))
        NumberField(typed, { typed = it }, "Время круга", "с", placeholder = Ru.one(l.seconds))
        Text(
            if (time != null) "Будет ${Ru.lapTenth(time)}. Остальные круги не меняются."
            else "Впиши секунды, например «83» или «83,4». Или как на часах: «1:23».",
            style = T.secondary(13.sp).copy(color = if (typed.isNotBlank() && time == null) F.c.warn else F.c.text2),
        )
        if (time != null) {
            TextButton({ save(forma.core.run.LapEdit.setTime(laps, i, time)) }) { Text("Поставить ${Ru.lapTenth(time)}", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
        }
        if (l.rep != null) {
            TextButton({ open = null }) { Text("Отмена", style = T.body(15.sp)) }
            return@FCard
        }
        TextButton({ save(forma.core.run.LapEdit.split(laps, i)) }) { Text("Разделить на 2 круга", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
        if (forma.core.run.LapEdit.editable(laps, i + 1)) {
            TextButton({ save(forma.core.run.LapEdit.merge(laps, i)) }) { Text("Соединить со следующим", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
        }
        if (i > 0 && forma.core.run.LapEdit.editable(laps, i - 1)) {
            TextButton({ save(forma.core.run.LapEdit.merge(laps, i - 1)) }) { Text("Соединить с предыдущим", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
        }
        // A touch or a key in a jog between reps: no neighbour to join it to, and it is no lap at all.
        TextButton({ save(forma.core.run.LapEdit.remove(laps, i)) }) { Text("Убрать этот круг", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.warn)) }
        TextButton({ open = null }) { Text("Отмена", style = T.body(15.sp)) }
    }
}

/** Laps to tap, each with its index in the run's laps: «49 с» in a rep, «5 · 2:21» with its number outside the reps. */
@Composable
private fun LapChips(group: List<IndexedValue<forma.core.run.Lap>>, numbered: Boolean, onOpen: (Int) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        group.forEach { (i, l) ->
            val time = (if (l.rough) "≈" else "") + Ru.lap(l.seconds)
            forma.app.ui.components.Chip(
                if (numbered) "${l.number} · $time" else time, false, { onOpen(i) },
                minWidth = 0.dp, kind = forma.app.ui.components.ChipKind.ACTION,
            )
        }
    }
}

/** The time of each kilometre on the road, as bars and as numbers. */
@Composable
private fun KmSplitsCard(splits: List<Double>) {
    Section("По километрам", gap = 6.dp) {
        forma.app.ui.components.BarChart(
            splits, F.c.endurance.copy(alpha = 0.55f), highlight = null, floor = splits.min() * 0.85,
            xLabels = splits.indices.map { "${it + 1}" },
            description = "Время каждого километра: ${splits.joinToString(", ") { Ru.pace(it) }}",
        )
        Text(splits.mapIndexed { i, s -> "${i + 1} км ${Ru.pace(s)}" }.joinToString(" · "), style = T.number(13.sp, FontWeight.SemiBold))
        Text("Чем выше столбик, тем медленнее километр.", style = T.secondary(13.sp))
    }
}

/**
 * The fitness a trial set, in what it means for the goal: «Прогноз на 1500 м: 5:31». Null without a goal: the fitness
 * number itself is no word for the screen (30 October: no VDOT on the main screens). Not «форма»: that word is the
 * app's name. The distance as «Прогресс» and the trial's own line write the goal: metres up to 3000, then «10 км».
 */
internal fun formLine(vdot: Double, goal: forma.core.model.RunGoal?): String? {
    goal ?: return null
    val m = goal.meters
    val dist = Ru.nobreak(if (m <= 3000) "$m м" else goalDistance(m))
    return "Прогноз на $dist: ${Ru.clock(forma.core.run.Vdot.predictSeconds(vdot, m.toDouble()).roundToInt())}"
}

private const val BODY = "Что это даёт телу"

/** Read this many times after runs of a type, "what it gives the body" folds away (a tap opens it). */
internal const val BODY_SHOWN = 3

/**
 * The run talked through: how it went against what it was for (laps on target and how even, the easy pace kept, the
 * trial against the goal), the effort against the plan, what it trains and how long before the next hard day.
 */
@Composable
fun RunDebrief(workout: forma.app.data.WorkoutEntity, run: RunEntity, summary: RunSummary?) {
    val repo = LocalRepo.current
    val profile by repo.store.profile.collectAsState(initial = null)
    val plan = remember(run.planJson) { runCatching { AppJson.decodeFromString(forma.core.run.RunWorkout.serializer(), run.planJson) }.getOrNull() } ?: return
    val items = remember(plan, run, summary, workout.rpe, profile?.runGoal) {
        val trial = summary?.outcomes?.filterIsInstance<forma.core.run.RunOutcome.TestTime>()?.firstOrNull()?.let { it.meters to it.seconds }
        // Reached or not, as the plan counted it (fitness against the goal's, not rounded seconds).
        val reached = if (trial != null) summary?.outcomes?.any { it is forma.core.run.RunOutcome.GoalReached } == true else null
        val held = summary?.outcomes?.filterIsInstance<forma.core.run.RunOutcome.TestFromPart>()?.firstOrNull()?.let { it.meters to it.seconds }
        // The rating read on the runner's own scale where the plan read it so (else «Тяжесть» and the plan disagree).
        val own = summary?.outcomes?.filterIsInstance<forma.core.run.RunOutcome.OwnScale>()?.firstOrNull()?.offset ?: 0
        forma.core.run.RunReview.of(
            forma.core.run.RunReview.Run(
                plan, summary?.laps.orEmpty(), workout.rpe, run.movingSec, run.avgPace, run.workPace, trial, run.completed, reached, held, summary?.strides, summary?.jog,
                ownScale = own,
            ),
            profile?.runGoal,
        )
    }
    // "What it gives the body" says the same after every run of a type: read a few times, it folds away. Counted once
    // per run shown, a turn of the phone or a step back to the screen not again; the count as it was when the screen
    // opened decides (the count going up must not fold it while read).
    val key = plan.type.name
    val seenNow = forma.app.ui.LocalSettings.current.bodySeen[key] ?: 0
    val seen = androidx.compose.runtime.saveable.rememberSaveable(workout.id) { seenNow }
    var counted by androidx.compose.runtime.saveable.rememberSaveable(workout.id) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(workout.id) {
        if (counted) return@LaunchedEffect
        counted = true
        runCatching { repo.updateSettings { it.copy(bodySeen = it.bodySeen + (key to (it.bodySeen[key] ?: 0) + 1)) } }
    }
    var bodyOpen by remember(workout.id) { mutableStateOf(false) }
    if (items.isEmpty()) return
    Section("Разбор", gap = 0.dp) {
        items.forEachIndexed { i, it ->
            if (i > 0) Hairline()
            val folded = it.title == BODY && seen >= BODY_SHOWN && !bodyOpen
            // «Минимализм» keeps its headings white, the judgement a small mark beside them.
            val flat = F.shape.flat
            // Read a few times already: a row that opens, as every other fold of the app.
            if (it.title == BODY && seen >= BODY_SHOWN) {
                forma.app.ui.components.FoldRow(it.title, bodyOpen) { bodyOpen = !bodyOpen }
                if (!folded) Text(it.text, style = T.body(15.sp), modifier = Modifier.padding(bottom = 10.dp))
            } else Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val tone = when (it.tone) {
                    1 -> F.c.good
                    -1 -> F.c.warn
                    else -> F.c.text
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (flat && it.tone != 0) Icon(if (it.tone > 0) Ic.check else Ic.info, null, tint = tone, modifier = Modifier.size(16.dp))
                    Text(it.title, style = T.body(16.sp, FontWeight.Bold).copy(color = if (flat) F.c.text else tone))
                }
                Text(it.text, style = T.body(15.sp))
            }
        }
    }
}
