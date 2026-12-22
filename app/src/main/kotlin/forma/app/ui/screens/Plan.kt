package forma.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.LiftPlan
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.components.FCard
import forma.app.ui.components.FitTitle
import forma.app.ui.components.Fold
import forma.app.ui.components.GhostButton
import forma.app.ui.components.Hairline
import forma.app.ui.components.LineBadge
import forma.app.ui.components.NameValue
import forma.app.ui.components.SectionLabel
import forma.app.ui.components.gymLine
import forma.app.ui.components.lineLetter
import forma.app.ui.components.lineName
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import forma.app.ui.components.ListRow
import forma.app.ui.components.NumText
import forma.app.ui.components.Section
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.app.ui.theme.titleText
import forma.core.plan.ProgramGenerator
import forma.core.plan.SessionKind
import forma.core.plan.Template
import forma.core.run.RunWorkout
import forma.core.text.Ru
import kotlinx.coroutines.launch

@Composable
fun PlanScreen() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val program by repo.store.program.collectAsState(initial = null)
    val profile by repo.store.profile.collectAsState(initial = null)
    val p = program ?: return
    val today = forma.app.ui.rememberToday(repo)
    val lifting by repo.store.liftState.collectAsState(initial = forma.app.data.LiftState())
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    ScrollScreen {
        NameValue(
            Modifier.padding(top = 4.dp), gap = 12.dp, whole = true,
            name = { Text("План", Modifier.semantics { heading() }, style = T.title(22.sp)) },
            value = { Text(weekLabel(p, today), style = T.secondary(15.sp)) },
        )
        // What the gym's week is like, when it is not like the others.
        val cycle = if (p.templates.isEmpty()) null else cycleWords(p, today, lifting.reactiveDeloadStart, lifting.deloadMovedFrom)?.second
        if (cycle != null && cycle != ORDINARY_WEEK) {
            Text(cycle.replaceFirstChar { c -> c.uppercase() }.let { w -> if (w.count { c -> c == '.' } == 1) w.trimEnd('.') else w }, style = T.secondary(15.sp))
        }
        PauseNow(settings, today)
        ScreenHint(Hints.PLAN, Hints.PLAN_TEXT)

        // A due trial is the next hard day only: the hard days after it show what comes after the trial.
        val runState by repo.store.runState.collectAsState(initial = null)
        val trialOn by produceState<java.time.LocalDate?>(null, p, today, runState, settings.daySwaps) { value = repo.trialDay(today) }
        val weekMonday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val weekItems by remember(weekMonday) { repo.weekFlow(weekMonday) }.collectAsState(initial = emptyList())
        // Days of this week changed places (the coach's swap_days, [forma.core.plan.DaySwap]): the list below is the week
        // as it stands, said in one line with the way back — the last change, while nothing of its two days is done or
        // started.
        val swapped = forma.core.plan.DaySwaps.of(today, settings.daySwaps)
        // The hard run moved a day later on the missed «Низ» card: both of its days say so, as «Сегодня» and the day do.
        val moved by produceState<forma.app.data.MovedRun?>(null, weekItems, settings, today) { value = repo.movedRun(today) }
        if (swapped.isNotEmpty()) {
            val active by remember { repo.db.workouts().observeActive() }.collectAsState(initial = null)
            val back by produceState(false, swapped, weekItems, active, today) { value = repo.canSwapBack(swapped.last(), today) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("На этой неделе ${forma.core.plan.DaySwaps.names(swapped)} поменяны местами.", style = T.secondary(14.sp), modifier = Modifier.weight(1f))
                if (back) Text(
                    "Вернуть", style = T.body(14.sp, FontWeight.SemiBold).copy(color = F.c.accent),
                    modifier = Modifier.clickable(onClickLabel = "Вернуть дни на свои места") { scope.launch { repo.swapBack(swapped.last(), today) } }
                        .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                )
            }
        }
        WeekRows(p, weekMonday, today, weekItems, trialOn, settings.daySwaps, moved)

        if (p.templates.isNotEmpty()) {
            // The sessions closed: their badges, names and days; the exercises a tap away (22 December: three lists of
            // twenty rows stood between the week and everything under them).
            Column {
                SectionLabel("Тренировки в зале")
                // In the order of the week, as they come.
                p.templates.sortedBy { t -> (1..7).firstOrNull { d -> p.week.on(d).any { it.templateId == t.id } } ?: 8 }.forEachIndexed { i, t ->
                    if (i > 0) Hairline()
                    key(t.id) { TemplateRows(t, p) }
                }
                Hairline()
            }
        }

        Column {
            PlanRow("Цель, дни и данные") { nav.push(Screen.Profile) }
            if (p.templates.isNotEmpty()) {
                Hairline()
                // «Идеальный план»: what could be better in the gym plan and why — taken only by choice. An offer for the
                // legs is seen here, not only inside (research legs-norm-for-runners+D3, owner 25 Nov).
                val advice by produceState<forma.core.plan.PlanAdvisor.Advice?>(null, p, lifting, settings) { value = runCatching { repo.planAdvice() }.getOrNull() }
                val ideas = advice?.changes?.size ?: 0
                PlanRow("Идеальный план", if (ideas > 0) "$ideas\u00A0${Ru.plural(ideas, "идея", "идеи", "идей")}" else null, advice?.nudge) { nav.push(Screen.IdealPlan) }
                Hairline()
                // What one likes and does not want, per movement — the plan follows.
                PlanRow("Мои упражнения") { nav.push(Screen.MyExercises) }
            }
            if (settings.pauseOn(today) == null) {
                Hairline()
                PauseRow(today)
            }
            Hairline()
            // The wizard again: split, accents and the rest asked one by one, the program shown before it is saved.
            PlanRow("Собрать программу заново") { nav.push(Screen.ProgramWizard) }
            // Why the week is laid out so: a tap away (23 November: eleven lines between the week and the gym). Each day's
            // own reasons are on the day.
            val why = forma.core.plan.Scheduler.shown(p.week.notes)
            if (why.isNotEmpty()) Fold("Почему неделя такая") { why.forEach { Text(it, style = T.secondary(15.sp)) } }
        }
    }
}

/** A way on from the plan: its name, what is there in a word ([value]), a tap opens it. */
@Composable
private fun PlanRow(title: String, value: String? = null, note: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            NameValue(
                name = { Text(title, style = T.body(16.sp, FontWeight.SemiBold)) },
                value = { if (value != null) Text(value, style = T.secondary(15.sp)) },
            )
            if (note != null) Text(Ru.glue(note), style = T.secondary(14.sp))
        }
        Icon(Ic.chevron, null, tint = F.c.text2, modifier = Modifier.size(16.dp))
    }
}

/** A gym session of the plan: its name, days and size; open, its exercises to change. */
@Composable
private fun TemplateRows(t: Template, p: forma.core.plan.Program) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val today = forma.app.ui.rememberToday(repo)
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    val plan by produceState<LiftPlan?>(null, t.id, settings) { value = runCatching { repo.liftPlan(t.id, today) }.getOrNull() }
    // A plan exercise by its position: the plan's own first, then the ones added for good.
    var editing by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(-1) }
    var open by androidx.compose.runtime.saveable.rememberSaveable(t.id) { androidx.compose.runtime.mutableStateOf(false) }
    val added = repo.addedTo(t.id, settings)
    Row(
        Modifier.testTag("session:${t.title}").fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = if (open) "Скрыть упражнения" else "Показать упражнения") { open = !open }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val line = gymLine(p, t.id)
        LineBadge(lineLetter(t.title), line.fill, line.ink)
        val days = (1..7).filter { d -> p.week.on(d).any { it.templateId == t.id } }.joinToString(", ") { DAY_SHORT[it - 1] }
        Text(lineName(t.title), style = T.body(16.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f).semantics { contentDescription = t.title })
        if (days.isNotEmpty()) Text(days, style = T.secondary(15.sp))
        Icon(Ic.chevron, null, tint = F.c.text2, modifier = Modifier.size(16.dp).rotate(if (open) -90f else 90f))
    }
    if (open) {
        // This week's reserve is said once for the session; a row says only its own, where it is another (a hold has none).
        val reserve = plan?.items?.mapNotNull { reserveOf(it) }?.groupingBy { it }?.eachCount()?.maxByOrNull { it.value }?.key
        val size = plan?.let { l ->
            val sets = l.items.sumOf { it.prescription.sets }
            "${l.items.size}\u00A0${Ru.plural(l.items.size, "упражнение", "упражнения", "упражнений")}, $sets\u00A0${Ru.plural(sets, "подход", "подхода", "подходов")}. "
        }.orEmpty()
        reserve?.let {
            Text(
                size + if (it <= 0) "На этой неделе подходы до отказа." else "На этой неделе стоп, когда можешь ещё\u00A0$it. Нажми на упражнение, чтобы изменить его.",
                style = T.secondary(13.sp), modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        // With the person's own order (set through the coach) the rows follow the workout; otherwise the plan's order.
        // A row is known by its position: the plan's own first, then the ones added for good.
        val ownOrder = !settings.order[t.id].isNullOrEmpty()
        val at = plan?.items?.takeIf { ownOrder }?.withIndex()?.associate { it.value.position to it.index }
        val rows = (0 until t.slots.size + added.size).let { all -> if (at == null) all.toList() else all.sortedBy { at[it] ?: Int.MAX_VALUE } }
        if (ownOrder) Text("Свой порядок упражнений. Обычный может вернуть тренер.", style = T.secondary(13.sp), modifier = Modifier.padding(bottom = 10.dp))
        fun itemAt(pos: Int) = plan?.items?.firstOrNull { it.position == pos && it.addedForGood == (pos >= t.slots.size) }
        val removed = rows.filter { it < t.slots.size && t.slots[it].exerciseId in settings.removed && plan != null && itemAt(it) == null }
        fun nameAt(pos: Int): String {
            val id = if (pos < t.slots.size) t.slots[pos].exerciseId.let { settings.swaps[it] ?: it } else added[pos - t.slots.size]
            return itemAt(pos)?.name ?: forma.core.model.Catalog.find(id)?.name ?: id
        }
        (rows - removed.toSet()).forEach { pos ->
            val item = itemAt(pos)
            val slot = item?.slot ?: t.slots.getOrNull(pos) ?: repo.addedPlanned(added[pos - t.slots.size])
            Hairline()
            Row(Modifier.fillMaxWidth().clickable { editing = pos }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(nameAt(pos), style = T.body(15.sp, FontWeight.SemiBold))
                    Text(
                        specLine(slot, timed(item?.exerciseId ?: slot.exerciseId), reserveOf(item)?.takeIf { it != reserve }) + if (pos >= t.slots.size) " · добавлено тобой" else "",
                        style = T.secondary(13.sp),
                    )
                }
                if (item != null) NumText(prescriptionShort(item.prescription.sets, item.prescription.reps, item.prescription.weight, item.exerciseId), style = T.number(15.sp, FontWeight.Bold))
            }
        }
        // Taken out for good: a line, not grey rows among the exercises of every session (his calves and plank).
        if (removed.isNotEmpty()) {
            Fold("Убрано из плана: ${removed.size}", gap = 0.dp) {
                removed.forEach { pos ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(nameAt(pos), style = T.body(15.sp).copy(color = F.c.text2), modifier = Modifier.weight(1f))
                        Text(
                            "Вернуть", style = T.body(14.sp, FontWeight.SemiBold).copy(color = F.c.accent),
                            modifier = Modifier.clickable { scope.launch { repo.setRemoved(t.slots[pos].exerciseId, false) } }.padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
        GhostButton(
            "Добавить упражнение", { nav.push(Screen.Library(forma.app.ui.LibraryMode.AddToPlan(t.id))) },
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), height = 48.dp,
        )
    }
    val e = editing
    val own = t.slots.getOrNull(e)
    val addedId = if (e >= t.slots.size) added.getOrNull(e - t.slots.size) else null
    // What the plan itself sets for this exercise (the user's changes are kept apart, so "как в плане" is always known);
    // with a single-joint exercise in the place of a heavy lift, what the plan sets for that one.
    val planned = own?.let { forma.app.data.TrainingRepository.plannedFor(it, settings) } ?: addedId?.let { repo.addedPlanned(it) }
    if (planned != null) {
        val planId = own?.exerciseId ?: planned.exerciseId
        // Where its sets, reps and rest are kept: under the plan's exercise, or for one added to this day, under the day.
        val key = if (own != null) planId else forma.app.data.TrainingRepository.addedKey(t.id, planId)
        val item = plan?.items?.firstOrNull { it.position == e && it.addedForGood == (own == null) }
        val kept = t.slots.count { it.exerciseId !in settings.removed } + added.size
        // The weight step belongs to the exercise done (after a swap, the one in its place), not to the plan's slot.
        val exId = item?.exerciseId ?: (if (own != null) settings.swaps[planId] else null) ?: planId
        val ex = forma.core.model.Catalog.find(exId)
        val loaded = ex != null && (ex.load == forma.core.model.LoadKind.EXTERNAL || ex.load == forma.core.model.LoadKind.BODYWEIGHT_PLUS)
        PlanExerciseDialog(
            name = item?.name ?: ex?.name ?: planId,
            // From the settings, not the plan being loaded: opened in that moment, an unchanged save kept the override.
            sets = settings.sets[key]?.coerceIn(1, forma.app.data.TrainingRepository.MAX_SETS) ?: planned.sets,
            planned = planned.sets,
            reps = settings.reps[key]?.takeIf { it.size == 2 }?.let { it[0] to it[1] } ?: (planned.repMin to planned.repMax),
            plannedReps = planned.repMin to planned.repMax,
            timed = ex?.load == forma.core.model.LoadKind.TIMED,
            rest = settings.rest[key] ?: planned.restSec,
            plannedRest = planned.restSec,
            canRemove = kept > 1,
            step = if (loaded) settings.steps[exId] ?: ex!!.step else null,
            defaultStep = ex?.step ?: 2.5,
            stepFrom = settings.stepsFrom[exId] ?: 0.0,
            stack = ex?.equipment == forma.core.model.Equipment.MACHINE || ex?.equipment == forma.core.model.Equipment.CABLE,
            heaviest = settings.heaviest[exId] ?: 0.0,
            // Where «Самый большой вес» starts when it is set: the weight the plan gives now.
            current = item?.prescription?.weight ?: 0.0,
            onSave = { n, reps, rest, st, from, most ->
                scope.launch {
                    repo.tunePlan(key, planned, n, reps, rest)
                    if (st != null && ex != null) repo.setStep(exId, st, ex.step, from)
                    if (ex != null && most != (settings.heaviest[exId] ?: 0.0)) repo.setHeaviest(exId, most.takeIf { it > 0 })
                }
                editing = -1
            },
            onSwap = {
                editing = -1
                nav.push(
                    Screen.Library(
                        if (own != null) forma.app.ui.LibraryMode.SwapInPlan(planId, item?.exerciseId ?: planId)
                        else forma.app.ui.LibraryMode.SwapAdded(t.id, planId),
                    ),
                )
            },
            onRemove = {
                scope.launch { if (own != null) repo.setRemoved(planId, true) else repo.removeAdded(t.id, planId) }
                editing = -1
            },
            removeNote = if (own != null) "Вернуть можно внизу тренировки, в строке «Убрано из плана»." else "Добавить снова можно кнопкой «Добавить упражнение».",
            swapNote = if (own != null && planned != own) {
                "Вместо «${forma.core.model.Catalog.find(own.exerciseId)?.name ?: own.exerciseId}» теперь упражнение на одну мышцу. " +
                    "Ему нужны другие повторы: ${swapNote(own, planned)}."
            } else null,
            onHistory = {
                editing = -1
                nav.push(Screen.Exercise(exId))
            },
            onDismiss = { editing = -1 },
        )
    }
}

private fun timed(exerciseId: String) = forma.core.model.Catalog.find(exerciseId)?.load == forma.core.model.LoadKind.TIMED

/**
 * This week's reserve of a plan row, the number the workout gives (23 November: the plan said «оставь 2» for the squat
 * the workout asked to stop with 3 left). None for a hold, while the weight is being found, or before the plan has loaded.
 */
private fun reserveOf(item: forma.app.data.LiftItem?): Int? =
    item?.takeIf { !it.prescription.calibrate && !timed(it.exerciseId) }?.prescription?.rir

/** "6–10 повторов · отдых 2:00" for a plan row, with its own [reserve] where it is not the session's; the sets stand at the right. */
private fun specLine(s: forma.core.strength.SlotSpec, timed: Boolean, reserve: Int?): String =
    "${s.repMin}–${s.repMax}\u00A0${if (timed) "с" else "повторов"}" +
        (reserve?.let { if (it <= 0) " · до отказа" else " · оставь\u00A0$it" } ?: "") +
        " · отдых\u00A0${Ru.clock(s.restSec)}"

/** Rep ranges to pick from: strength, strength and size, size, size and endurance. */
private val REP_RANGES = listOf(3 to 5, 5 to 8, 6 to 10, 8 to 12, 10 to 15, 12 to 20)
private val HOLD_RANGES = listOf(20 to 40, 30 to 60, 45 to 90)
private val REST_OPTIONS = listOf(60, 90, 120, 180, 240, forma.app.data.TrainingRepository.MAX_REST)

/** "было 3×5–8, стало 3×10–15": what a swap changed in the numbers. */
internal fun swapNote(was: forma.core.strength.SlotSpec, now: forma.core.strength.SlotSpec): String =
    "было ${was.sets}×${was.repMin}–${was.repMax}, стало ${now.sets}×${now.repMin}–${now.repMax}"

/** One exercise of the plan from now on: sets, rep range, rest, the weight step, another exercise in its place, or out. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlanExerciseDialog(
    name: String, sets: Int, planned: Int, reps: Pair<Int, Int>, plannedReps: Pair<Int, Int>, timed: Boolean,
    rest: Int, plannedRest: Int, canRemove: Boolean, step: Double?, defaultStep: Double, stepFrom: Double = 0.0, stack: Boolean = false,
    heaviest: Double = 0.0, current: Double = 0.0,
    onSave: (Int, Pair<Int, Int>, Int, Double?, Double?, Double) -> Unit, onSwap: () -> Unit, onRemove: () -> Unit, removeNote: String,
    swapNote: String?, onHistory: () -> Unit, onDismiss: () -> Unit,
) {
    var n by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(sets) }
    var lo by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(reps.first) }
    var hi by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(reps.second) }
    var rs by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(rest) }
    var st by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(step) }
    // Buttons, not a text field: a field in this dialog never lets the screen settle (tests hang on it).
    var from by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableDoubleStateOf(stepFrom) }
    // The stack's last weight; 0 — none set.
    var most by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableDoubleStateOf(heaviest) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text(name, style = T.title(20.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                swapNote?.let { Text(it, style = T.secondary(13.sp).copy(color = F.c.text)) }
                Text("Подходов в каждой тренировке", style = T.secondary(13.sp))
                forma.app.ui.components.Stepper(
                    "$n", if (n == planned) "как в плане" else "в плане $planned",
                    { n = (n - 1).coerceAtLeast(1) }, { n = (n + 1).coerceAtMost(forma.app.data.TrainingRepository.MAX_SETS) },
                    Modifier.fillMaxWidth(), "Меньше подходов", "Больше подходов",
                )
                Text(if (timed) "Секунд в подходе" else "Повторов в подходе", style = T.secondary(13.sp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ((if (timed) HOLD_RANGES else REP_RANGES) + plannedReps).distinct().sortedWith(compareBy({ it.first }, { it.second })).forEach { r ->
                        forma.app.ui.components.Chip("${r.first}–${r.second}", lo == r.first && hi == r.second, { lo = r.first; hi = r.second }, minWidth = 64.dp)
                    }
                }
                if (lo != plannedReps.first || hi != plannedReps.second) {
                    Text(
                        "В плане ${plannedReps.first}–${plannedReps.second}." +
                            if (timed) "" else " Вес подстроится под новые повторы.",
                        style = T.secondary(13.sp),
                    )
                }
                Text("Отдых между подходами", style = T.secondary(13.sp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (REST_OPTIONS + plannedRest).distinct().sorted().forEach { v ->
                        forma.app.ui.components.Chip(Ru.clock(v), rs == v, { rs = v }, minWidth = 64.dp)
                    }
                }
                Text(
                    if (rs != plannedRest) "В плане ${Ru.clock(plannedRest)}. Свой отдых будет одинаковым после любого подхода."
                    else "Это среднее. После тяжёлого подхода отдых дольше, после лёгкого короче. Своё время будет одинаковым.",
                    style = T.secondary(13.sp),
                )
                val chosen = st
                if (chosen != null) {
                    // Weights come in the steps a gym really has: with 2.5 kg plates the barbell goes in 5 kg steps.
                    Text("Шаг веса в твоём зале", style = T.secondary(13.sp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (listOf(1.0, 2.0, 2.5, 5.0) + defaultStep).distinct().sorted().forEach { v ->
                            forma.app.ui.components.Chip(Ru.kg(v), chosen == v, { st = v }, Modifier.weight(1f), minWidth = 0.dp)
                        }
                    }
                    // A machine stack that starts at a weight: 9, 14, 19 … is a 5 kg step from 9 (machines and cables only).
                    if (stack || from > 0) Text("Первый вес тренажёра, если он не с нуля (9, 14, 19 …)", style = T.secondary(13.sp))
                    if (stack || from > 0) forma.app.ui.components.Stepper(
                        if (from > 0) Ru.kg(from) else "0", "кг",
                        onMinus = { from = (from - 1).coerceAtLeast(0.0) }, onPlus = { from = (from + 1).coerceAtMost(100.0) },
                        minusLabel = "Первый вес меньше", plusLabel = "Первый вес больше",
                    )
                    if (stack || from > 0) Text(
                        if (from > 0) "Вес будет только ${listOf(0, 1, 2, 3).joinToString(", ") { Ru.kg(from + it * chosen) }} … кг."
                        else "Вес кратен шагу: ${listOf(1, 2, 3).joinToString(", ") { Ru.kg(it * chosen) }} … кг.",
                        style = T.secondary(13.sp),
                    )
                    // The stack's last weight (Denis's lat pulldown ends at 92): the plan goes no heavier, the reps grow there.
                    if (stack || most > 0) {
                        Text("Самый большой вес тренажёра", style = T.secondary(13.sp))
                        // Not set yet: the first press gives the plan's weight now (on the steps), then a step at a time.
                        val start = forma.core.floorTo(current.takeIf { it > 0 } ?: (from + 20 * chosen), chosen, from)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            forma.app.ui.components.Stepper(
                                if (most > 0) Ru.kg(most) else "нет", if (most > 0) "кг" else "",
                                onMinus = { most = if (most <= 0) start else (most - chosen).takeIf { it >= maxOf(chosen, from) - 1e-9 } ?: most },
                                onPlus = { most = if (most <= 0) start else most + chosen },
                                modifier = Modifier.weight(1f), minusLabel = "Самый большой вес меньше", plusLabel = "Самый большой вес больше",
                            )
                            forma.app.ui.components.Chip("Нет", most <= 0, { most = 0.0 }, minWidth = 56.dp)
                        }
                        if (most > 0) Text("Выше ${Ru.kg(most)}\u00A0кг вес не растёт, дальше растут повторы.", style = T.secondary(13.sp))
                    }
                }
                GhostButton("История и прогресс", onHistory, Modifier.fillMaxWidth())
                GhostButton("Заменить упражнение", onSwap, Modifier.fillMaxWidth())
                if (canRemove) {
                    GhostButton("Убрать из плана", onRemove, Modifier.fillMaxWidth(), color = F.c.bad)
                    Text(removeNote, style = T.secondary(13.sp))
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({ onSave(n, lo to hi, rs, st, from, most) }) { Text("Сохранить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text("Отмена", style = T.body(15.sp)) } },
    )
}

/** A pause that holds today: until when, and the way back. The end is that of the longest one (not of a shorter begun inside it). */
@Composable
private fun PauseNow(settings: forma.app.data.Settings, today: java.time.LocalDate) {
    val repo = LocalRepo.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pause = settings.pauseOn(today) ?: return
    FCard(gap = 10.dp) {
        Text("Пауза до ${shortDate(java.time.LocalDate.ofEpochDay(pause[1]))}", style = T.title(20.sp))
        GhostButton("Вернуться сегодня", { scope.launch { repo.resume(today) } }, Modifier.fillMaxWidth())
    }
}

/** Vacation or illness: the plan stops expecting sessions and brings the person back gently. Asked before it starts (23 November). */
@Composable
private fun PauseRow(today: java.time.LocalDate) {
    val repo = LocalRepo.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var asking by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var weeks by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(1) }
    PlanRow("Пауза") { asking = true }
    if (!asking) return
    val until = today.plusDays(weeks * 7L - 1)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { asking = false },
        containerColor = F.c.surface,
        title = { Text("Пауза до ${shortDate(until)}", style = T.title(20.sp)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3).forEach { w -> forma.app.ui.components.Chip(Ru.weeks(w), weeks == w, { weeks = w }, Modifier.weight(1f)) }
                }
                Text("После паузы цикл начнётся заново, первые тренировки будут легче.", style = T.secondary(14.sp))
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({ asking = false; scope.launch { repo.pause(today, until) } }) {
                Text("Поставить паузу", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent))
            }
        },
        dismissButton = { androidx.compose.material3.TextButton({ asking = false }) { Text("Отмена", style = T.body(15.sp)) } },
    )
}
