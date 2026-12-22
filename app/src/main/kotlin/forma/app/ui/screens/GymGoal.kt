package forma.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import forma.app.data.CoachActions
import forma.app.data.GymGoals
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.Screen
import forma.app.ui.components.Chip
import forma.app.ui.components.FCard
import forma.app.ui.components.GhostButton
import forma.app.ui.components.Hairline
import forma.app.ui.components.PrimaryButton
import forma.app.ui.components.Section
import forma.app.ui.components.SectionLabel
import forma.app.ui.components.TopBar
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.core.model.Catalog
import forma.core.model.LiftGoal
import forma.core.strength.GymGoal
import forma.core.text.Ru
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * «Цель в зале»: one lift to a weight. The way to it from the person's own sessions as it is typed, and what the plan
 * changes for it — made only with the person's «Поставить цель и подстроить план»; «Только цель» leaves the plan alone.
 */
@Composable
fun GymGoalScreen() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val profile by repo.store.profile.collectAsState(initial = null)
    val program by repo.store.program.collectAsState(initial = null)
    val settings by repo.store.settings.collectAsState(initial = forma.app.data.Settings())
    val p = profile ?: return
    val old = p.liftGoal
    val candidates by produceState(emptyList<String>(), program, settings) { value = GymGoals.candidates(repo) }
    var id by rememberSaveable { mutableStateOf(old?.exerciseId) }
    var kgText by rememberSaveable { mutableStateOf(old?.kg?.let { Ru.kg(it) } ?: "") }
    var reps by rememberSaveable { mutableStateOf(old?.reps ?: 1) }
    var dateText by rememberSaveable {
        // A date gone by is not offered again: it would only block saving until cleared.
        mutableStateOf(old?.date?.takeIf { it > repo.today().toEpochDay() }?.let { LocalDate.ofEpochDay(it).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) } ?: "")
    }
    val chosen = id ?: candidates.firstOrNull()
    val typed = kgText.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it in 1.0..500.0 }
    // On the lift's step in this gym: a weight that cannot be put on is no goal to test.
    val kg = typed?.let { t -> chosen?.let { c -> settings.onSteps(Catalog[c]).roundW(t).takeIf { it > 0 } } ?: t }
    val today = repo.today()
    val date = if (dateText.isBlank()) null else parseRaceDay(dateText, today)?.takeIf { it.isAfter(today) }
    val dateBad = dateText.isNotBlank() && date == null
    val draft = if (chosen != null && kg != null && !dateBad) LiftGoal(chosen, kg, reps, date?.toEpochDay()) else null
    val path by produceState<GymGoal.Path?>(null, draft) { value = draft?.let { GymGoals.path(repo, it) } }
    val words by produceState<String?>(null, draft) { value = draft?.let { GymGoals.words(repo, it) } }
    val proposal by produceState<GymGoals.Proposal?>(null, chosen, program, settings) {
        val prog = program
        value = if (chosen != null && prog != null) GymGoals.propose(CoachActions.places(repo), prog, p.experience, chosen) else null
    }
    fun save(adjust: Boolean) {
        val g = draft ?: return
        scope.launch {
            repo.setLiftGoal(g, adjust)
            nav.back()
        }
    }
    ScrollScreen {
        TopBar("Цель в зале", onBack = { nav.back() })
        if (candidates.isEmpty()) {
            Text(
                "Поставить цель пока не на что. Нужно упражнение с весом на несколько мышц, например жим, присед или тяга.",
                style = T.body(15.sp),
            )
            return@ScrollScreen
        }
        // One line with the chosen lift; a tap opens the list (seven long names as chips stood in a column of their own).
        var picking by rememberSaveable { mutableStateOf(false) }
        Section("Упражнение", gap = 0.dp) {
            (if (picking) candidates else listOfNotNull(chosen)).forEachIndexed { i, c ->
                if (i > 0) Hairline()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected = c == chosen, role = Role.RadioButton) {
                        if (picking) id = c
                        picking = !picking
                    },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(Catalog[c].name, style = T.body(16.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    if (!picking) Icon(Ic.chevron, null, tint = F.c.text3, modifier = Modifier.size(16.dp).rotate(90f))
                    else if (c == chosen) Icon(Ic.check, null, tint = F.c.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
        val each = chosen?.let { if (Catalog[it].perHand) " (каждая гантель)" else "" }.orEmpty()
        NumberField(kgText, { kgText = it }, "Вес$each", "кг", keyboard = KeyboardType.Decimal, placeholder = "100")
        SectionLabel("На сколько раз")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1 to "1 раз", 3 to "3 раза", 5 to "5 раз").forEach { (n, label) -> Chip(label, reps == n, { reps = n }, Modifier.weight(1f)) }
        }
        NumberField(dateText, { dateText = it }, "Дата (необязательно)", "дд.мм", keyboard = KeyboardType.Text, placeholder = "15.03")
        Text(
            when {
                dateBad -> "Не похоже на дату или она уже прошла. Пиши число и месяц через точку, например 15.03."
                date != null -> "За ${GymGoal.TAPER_DAYS}\u00A0дней до ${Ru.date(date)} подходов станет вдвое меньше, вес тот же. В сам день проверка максимума."
                else -> "Если есть дата, впиши её. Перед ней подходов станет меньше, а в сам день будет проверка максимума."
            },
            style = T.secondary(13.sp).let { if (dateBad) it.copy(color = F.c.warn) else it },
        )
        if (typed != null && kg != null && kotlin.math.abs(kg - typed) > 1e-9) {
            Text("В твоём зале шаг веса ${Ru.kg(settings.onSteps(Catalog[chosen!!]).stepAt(kg))}\u00A0кг, поэтому цель ${Ru.kg(kg)}\u00A0кг.", style = T.secondary(13.sp))
        }
        if (draft != null) {
            Section("Путь к цели") {
                path?.share?.let { GoalBar(it) }
                words?.let { Text(it, style = T.body(15.sp)) }
            }
        }
        val pr = proposal
        if (pr != null) {
            Section("Что поменяется в плане", gap = 8.dp) {
                pr.lines.forEach { Text(it, style = T.body(15.sp)) }
                Text("Твои подходы и повторы в этом упражнении заменятся. Если их потом не трогать, после цели вернутся прежние.", style = T.secondary(14.sp))
            }
        }
        val done = path?.verdict == GymGoal.Verdict.DONE
        PrimaryButton("Поставить цель и подстроить план", { save(adjust = true) }, Modifier.fillMaxWidth(), enabled = draft != null && !done && pr != null)
        if (draft != null && !done) GhostButton("Только цель, план не трогать", { save(adjust = false) }, Modifier.fillMaxWidth())
        if (old != null) {
            GhostButton("Снять цель", {
                scope.launch {
                    repo.setLiftGoal(null, adjust = false)
                    nav.back()
                }
            }, Modifier.fillMaxWidth(), color = F.c.warn)
        }
    }
}

/** How much of the way is behind: a bar. */
@Composable
private fun GoalBar(share: Double) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(F.c.line)) {
        Box(Modifier.fillMaxWidth(share.toFloat().coerceIn(0.02f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(F.c.strength))
    }
}

/** «Прогресс → Сила»: the goal in the gym and the way to it, or a word on setting one. */
@Composable
fun GymGoalCard() {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val profile by repo.store.profile.collectAsState(initial = null)
    val rows by remember { repo.setRows() }.collectAsState(initial = emptyList())
    val goal = profile?.liftGoal
    val path by produceState<GymGoal.Path?>(null, goal, rows) { value = goal?.let { GymGoals.path(repo, it) } }
    val words by produceState<String?>(null, goal, rows) { value = goal?.let { GymGoals.words(repo, it) } }
    FCard(gap = 6.dp) {
        Text("Цель в зале", style = T.secondary(13.sp))
        if (goal == null) {
            Text("Например, пожать 100\u00A0кг. Приложение покажет, когда примерно это получится, и подстроит план.", style = T.body(14.sp))
            GhostButton("Поставить цель", { nav.push(Screen.GymGoal) }, Modifier.fillMaxWidth())
        } else {
            val ex = Catalog.find(goal.exerciseId)
            Text(
                "${ex?.name ?: goal.exerciseId} ${Ru.kg(goal.kg)} кг" + if (goal.reps > 1) " × ${goal.reps}" else "",
                style = T.title(24.sp).copy(color = F.c.strength),
            )
            path?.share?.let { GoalBar(it) }
            words?.let { Text(it, style = T.body(14.sp)) }
            GhostButton("Изменить цель", { nav.push(Screen.GymGoal) }, Modifier.fillMaxWidth())
        }
    }
}

/**
 * The goal's day on «Сегодня»: the test of the max — warm-ups to an opener, then the goal — first thing, fresh. Nothing
 * on other days.
 */
@Composable
fun GoalTestDayCard(today: LocalDate) {
    val repo = LocalRepo.current
    val profile by repo.store.profile.collectAsState(initial = null)
    val program by repo.store.program.collectAsState(initial = null)
    val goal = profile?.liftGoal?.takeIf { it.date == today.toEpochDay() } ?: return
    // The test as the day's session has it (from the max the way measures), and whether a session today has the lift.
    val day by produceState<GymGoal.TestDay?>(null, goal) { value = GymGoals.testDay(repo, goal) }
    val inPlan by produceState<Boolean?>(null, goal, program) {
        // Today as its week stands (days changed places for the week hold each other's sessions).
        value = program?.on(today, repo.store.settingsNow().daySwaps).orEmpty().filter { it.kind == forma.core.plan.SessionKind.LIFT }.any { s ->
            runCatching { repo.liftPlan(s.templateId!!, today).items.any { it.exerciseId == goal.exerciseId } }.getOrDefault(false)
        }
    }
    // «Так себе» or the first session after being sick: the session is lighter and holds no test.
    val unwell by produceState(false, goal) {
        value = repo.store.settingsNow().feelOn(today) == forma.app.data.Feel.LOW || repo.liftAfterSick(today)
    }
    val ex = Catalog.find(goal.exerciseId) ?: return
    FCard(gap = 6.dp, outline = F.c.strength.copy(alpha = 0.6f)) {
        Text("Сегодня день цели", style = T.title(20.sp))
        Text("${ex.name} ${Ru.kg(goal.kg)} кг" + if (goal.reps > 1) " × ${goal.reps}" else "", style = T.body(16.sp, FontWeight.Bold))
        val test = day
        when {
            inPlan == null -> {}
            unwell -> Text(
                "Сегодня тренировка облегчённая, максимум не проверяем. Перенеси дату цели на следующую силовую с этим упражнением: «Прогресс → Сила → Изменить цель».",
                style = T.body(14.sp),
            )
            test == null -> Text("Подходов с этим упражнением ещё не было, проверять нечего. Перенеси дату цели.", style = T.body(14.sp))
            inPlan == false -> Text(
                "Сегодня по плану нет силовой с этим упражнением. Перенеси дату цели на день с ним: «Прогресс → Сила → Изменить цель».",
                style = T.body(14.sp),
            )
            else -> {
                Text("Сегодня оно первое в силовой. Проверяй со страховкой.", style = T.body(14.sp))
                Text("Разминка: " + test.warmups.joinToString(", ") { "${Ru.kg(it.first)} × ${it.second}" } + ".", style = T.body(14.sp))
                Text(
                    "Попытки на 1 раз: " + test.attempts.joinToString(", потом ") { "${Ru.kg(it)} кг" } +
                        ". Между ними 3–5\u00A0минут. Если попытка пошла тяжело или не вышла, на этом всё. План после проверки прежний." +
                        if (goal.reps > 1) " Цель на ${goal.reps}\u00A0${Ru.plural(goal.reps, "раз", "раза", "раз")} пересчитана в вес на 1\u00A0раз." else "",
                    style = T.body(14.sp),
                )
            }
        }
    }
}
