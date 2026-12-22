package forma.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import forma.app.data.LiftItem
import forma.app.data.SetEntity
import forma.app.data.SlotReport
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.LocalSettings
import forma.app.ui.Screen
import forma.app.ui.Texts
import forma.app.ui.components.Banner
import forma.app.ui.components.Chip
import forma.app.ui.components.FitTitle
import forma.app.ui.components.NameValue
import forma.app.ui.components.NumText
import forma.app.ui.components.Stepper
import forma.app.ui.components.StepperGroup
import forma.app.ui.components.StepperSlot
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.app.ui.theme.titleText
import forma.core.model.Catalog
import forma.core.model.Equipment
import forma.core.model.LoadKind
import forma.core.strength.DoneSet
import forma.core.strength.Progression
import forma.core.text.Ru
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import forma.app.ui.components.BackButton
import forma.app.ui.components.LineButton
import forma.app.ui.components.LineCard
import forma.app.ui.components.Stop
import forma.app.ui.components.gymLine
import forma.app.ui.components.onLine
import forma.app.ui.components.railAhead
import forma.app.ui.components.ringAhead
import forma.app.ui.theme.LinePaint
import kotlin.math.roundToInt
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The fields and the hint of one exercise as they were before a set was logged or deleted: "Отменить" brings them back. */
private data class Fields(val weight: Double, val reps: Int, val rir: Int?, val advice: Pair<String, Int>?)

/**
 * What "Отменить" takes back: the set just logged ([setId]) or the one just deleted ([deleted]), at [position] of the
 * exercise [key]; the fields as they were before it, the rest it started, and the record it said on the next exercise's
 * card ([nextKey], with what was there before).
 */
private data class Undo(
    val at: Long, val position: Int, val key: String, val before: Fields,
    val setId: Long? = null, val deleted: SetEntity? = null, val startedRest: Boolean = false,
    val nextKey: String? = null, val nextBefore: Pair<String, Int>? = null,
)

/** How long "Отменить" stays after a set. */
private const val UNDO_MS = 8_000L

/** The session to open with "Завершить" asked at once: "Закончить «…»" when another one is started over it. */
internal var finishOnOpen: Long? = null

/** The next weight up from [w] on [ex]'s steps ([exerciseOf]): a weight off the steps lands on the next one there is. */
private fun gridUp(ex: forma.core.model.Exercise, w: Double): Double = ex.upFrom(w)

/** The next weight down from [w] on [ex]'s steps (finer below the light dumbbells' bound; a stack not below its first). */
private fun gridDown(ex: forma.core.model.Exercise, w: Double): Double = ex.downFrom(w)

/**
 * The exercise [id] on this gym's weight steps: the person's own step from [settings] (set on the plan, or by the coach
 * mid-session), or — before the settings are read — the one the session started with ([item]). The hints after a set
 * and the "−/+" buttons go by it: a 4 kg machine stack never gets a 5 kg jump, a stack from 9 by 5 goes 9, 14, 19.
 */
internal fun exerciseOf(id: String, settings: forma.app.data.Settings?, item: LiftItem? = null): forma.core.model.Exercise {
    val e = Catalog[id]
    if (settings != null) return settings.onSteps(e)
    val own = item?.takeIf { it.step != e.step || it.stepFrom > 0 } ?: return e
    return e.copy(step = own.step, fineStep = null, stepFrom = own.stepFrom)
}

/** Values being edited for the next set of one exercise. [exerciseId]: the exercise they were typed for (a swap puts another one at the same position). */
/**
 * The fields for the next set ([typed]: weight, reps and the reserve picked) after the logged sets were put right or a
 * set deleted: the weight and reps worked out from the sets as they are now ([after]) only while the fields still hold
 * what the sets before put there ([before]); a weight or reps typed since stay, and the reserve picked always stays —
 * «+» pressed for the next set, then the last set rated as its hint asks, must not bring the old weight back nor clear
 * the reserve (gym-04, the audit of November).
 */
internal fun fieldsAfterEdit(typed: Triple<Double, Int, Int?>, before: Pair<Double, Int>, after: Pair<Double, Int>): Triple<Double, Int, Int?> =
    if (typed.first == before.first && typed.second == before.second) Triple(after.first, after.second, typed.third) else typed

private class SetInput(val exerciseId: String, weight: Double, reps: Int) {
    var weight by mutableStateOf(weight)
    var reps by mutableIntStateOf(reps)
    var rir by mutableStateOf<Int?>(null)
}

/** Typed values per exercise, kept while another screen is on top and through rotation. */
private val InputsSaver = listSaver<SnapshotStateMap<Int, SetInput>, Any>(
    save = { m -> m.flatMap { (k, v) -> listOf(k, v.exerciseId, v.weight, v.reps, v.rir ?: -1) } },
    restore = { l ->
        mutableStateMapOf<Int, SetInput>().apply {
            l.chunked(5).forEach { (k, id, w, r, rir) ->
                put(k as Int, SetInput(id as String, w as Double, r as Int).also { it.rir = (rir as Int).takeIf { x -> x >= 0 } })
            }
        }
    },
)

/** In-session hints by exercise ("position:exerciseId": a swap at the same position starts clean), kept the same way. */
private val AdviceSaver = listSaver<SnapshotStateMap<String, Pair<String, Int>>, Any>(
    save = { m -> m.flatMap { (k, v) -> listOf(k, v.first, v.second) } },
    restore = { l -> mutableStateMapOf<String, Pair<String, Int>>().apply { l.chunked(3).forEach { (k, t, c) -> put(k as String, (t as String) to (c as Int)) } } },
)

/** The exercise at its place in the session: hints and warm-up marks belong to it, not to the position alone. */
private fun keyOf(item: LiftItem) = "${item.position}:${item.exerciseId}"

/**
 * The next exercise with sets left after the one at [position] in the order of the day, then from the start; null
 * when every other one is done. [count]: sets logged at a position.
 */
private fun nextOpen(items: List<LiftItem>, position: Int, count: (Int) -> Int): LiftItem? {
    val i = items.indexOfFirst { it.position == position }
    val order = if (i < 0) items else items.drop(i + 1) + items.take(i)
    return order.firstOrNull { it.position != position && count(it.position) < it.prescription.sets }
}

/**
 * The best one-rep estimate of the session if [set] raised it above both the exercise's best before ([best]) and the
 * sets before it today ([before]); null otherwise. Not for holds, a first-time search or an exercise never done.
 */
internal fun recordAfter(ex: forma.core.model.Exercise, p: forma.core.strength.Prescription, before: List<DoneSet>, set: DoneSet, best: Double?, bw: Double): Double? {
    if (best == null || best <= 0 || p.calibrate || ex.load == LoadKind.TIMED) return null
    val now = Progression.e1rmOf(ex, before + set, p, bw) ?: return null
    val earlier = Progression.e1rmOf(ex, before, p, bw) ?: 0.0
    return now.takeIf { it > best + 0.05 && it > earlier + 0.05 }
}

@Composable
fun WorkoutScreen(workoutId: Long) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Opened to be finished («Закончить»): taken at once, so it is never left set for a later opening.
    val finishAsked = remember(workoutId) { (finishOnOpen == workoutId).also { if (it) finishOnOpen = null } }
    // A rest saved before the system closed the app comes back with its time.
    LaunchedEffect(Unit) { forma.app.ui.RestTimer.restore(context) }
    // Back from the system's settings with exact alarms allowed: the end of the rest going on is set again, on time.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        forma.app.ui.RestTimer.reschedule(context)
        onPauseOrDispose {}
    }
    val workout by remember(workoutId) { repo.db.workouts().observe(workoutId) }.collectAsState(initial = null)
    // Null until read: the fields of an exercise with sets start from its last set, so they wait for the sets.
    val loaded by remember(workoutId) { repo.db.sets().observeFor(workoutId) }.collectAsState(initial = null)
    val profile by repo.store.profile.collectAsState(initial = null)
    val stored by repo.store.settings.collectAsState(initial = null)
    val today = forma.app.ui.rememberToday(repo)
    val w = workout ?: return
    val sets = loaded ?: return
    val plan = remember(w.planJson) { repo.planOf(w) } ?: return
    val bw = profile?.bodyWeightKg ?: 75.0
    // How far this person's "reps left" run off, learned from their "+" sets.
    val rirBias by produceState(0, workoutId) { value = repo.rirBias(before = workoutId) }
    fun corrected(s: SetEntity) = DoneSet(s.weight, s.reps, forma.core.strength.RirScale.correct(s.rir, rirBias))

    /**
     * A set as the person rated it: what the next set of this session goes by. Read through the person's correction
     * ([corrected]) the hint right after a set held the weight («5+» taken as «ещё 3»), while this screen opened again
     * worked it out before the correction was read and raised it (Denis, 25 November: «вес не сразу повышается, а только
     * при обновлении экрана»). As rated, at once and after coming back; rated too high, the next set shows it and the
     * hint takes the weight down again. The correction stays for the session's end (the next session's weights) and for
     * the records.
     */
    fun rated(s: SetEntity) = DoneSet(s.weight, s.reps, s.rir)

    // Keep the screen on in the gym.
    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val inputs = rememberSaveable(saver = InputsSaver) { mutableStateMapOf() }
    // Why the next set is as it is, said after every set (and where the next exercise starts) — not only when the weight
    // changes. Its numbers are in the fields under it.
    val advice = rememberSaveable(saver = AdviceSaver) { mutableStateMapOf() }
    // Warm-up sets ticked off ("position:exercise:i") or skipped ("…:skip"): not working sets, so not in the log or the progression.
    val warmMarks = rememberSaveable(saver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<String>, String>({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf() }
    val doneBy = sets.groupBy { it.position }
    fun count(position: Int) = doneBy[position]?.size ?: 0

    /** Where the fields of [item] start before its first set: the plan's weight, the start guess, or the empty bar. */
    fun planStart(item: LiftItem): Double {
        val p = item.prescription
        val e = exerciseOf(item.exerciseId, stored, item)
        return p.weight ?: p.startHint ?: if (e.load == LoadKind.EXTERNAL) (e.bar ?: item.step * 4) else 0.0
    }

    /**
     * The next set of [item] after [logged] (its sets so far): its weight and reps as [Progression.nextSet] works them
     * out, or the last set again once the planned ones are done, with the hint; the plan's start and no hint with none.
     */
    fun nextOf(item: LiftItem, logged: List<SetEntity>): Triple<Double, Int, Pair<String, Int>?> {
        val e = exerciseOf(item.exerciseId, stored, item)
        val last = logged.lastOrNull() ?: return Triple(planStart(item), item.prescription.reps, null)
        val ns = Progression.nextSet(e, item.prescription, logged.map(::rated), bw)
        return Triple(ns?.weight ?: last.weight, ns?.reps ?: last.reps, ns?.let { Texts.nextSet(e, it) to it.change })
    }

    /**
     * The fields and the hint of [item] after [logged] ([nextOf]). After a set put right or deleted ([was]: the sets
     * before that) the hint follows the sets as they are now, but the fields change only while they still hold what
     * [was] put there, and a reserve picked stays: «+» pressed for the next set, then the last set rated as its hint
     * asks, must not bring the old weight back nor clear the reserve picked (the audit of November).
     */
    fun resume(inp: SetInput, item: LiftItem, logged: List<SetEntity>, was: List<SetEntity>? = null) {
        val (weight, reps, hint) = nextOf(item, logged)
        val (w, r, rir) = if (was == null) Triple(weight, reps, inp.rir) else {
            val (wasWeight, wasReps) = nextOf(item, was)
            fieldsAfterEdit(Triple(inp.weight, inp.reps, inp.rir), wasWeight to wasReps, weight to reps)
        }
        inp.weight = w
        inp.reps = r
        inp.rir = rir
        if (hint != null) advice[keyOf(item)] = hint else advice.remove(keyOf(item))
    }

    fun input(item: LiftItem): SetInput {
        val had = inputs[item.position]
        had?.takeIf { it.exerciseId == item.exerciseId }?.let { return it }
        // Another exercise at this position (swapped in, or added after one was taken out): its own numbers, hints and
        // warm-up, never those of the one before.
        if (had != null) {
            val prefix = "${item.position}:"
            advice.keys.filter { it.startsWith(prefix) }.forEach { advice.remove(it) }
            warmMarks.removeAll { it.startsWith(prefix) }
        }
        val inp = SetInput(item.exerciseId, planStart(item), item.prescription.reps).also { inputs[item.position] = it }
        // Back to an exercise with sets: from the last of them, with the next set worked out again.
        val logged = doneBy[item.position].orEmpty()
        if (logged.isNotEmpty()) resume(inp, item, logged)
        return inp
    }
    var current by rememberSaveable { mutableIntStateOf(-1) }
    if (current < 0 && plan.items.isNotEmpty()) {
        current = plan.items.firstOrNull { count(it.position) < it.prescription.sets }?.position ?: plan.items.first().position
    }
    val item = plan.items.firstOrNull { it.position == current } ?: plan.items.firstOrNull { count(it.position) < it.prescription.sets } ?: plan.items.first()
    val ex = exerciseOf(item.exerciseId, stored, item)
    val inp = input(item)
    val note = stored?.notes?.get(item.exerciseId)
    // The stopwatch of a hold on the exercise shown: when it was started, null while it is not going. Here, not in the
    // stopwatch: «Подход сделан» pressed in place of «Стоп» takes the seconds held from it (the audit of November: the
    // plan's 30 s were saved and the stopwatch ran on into the next set), and a turn of the phone keeps it. Another
    // exercise starts with none.
    var holdFrom by rememberSaveable(keyOf(item)) { mutableStateOf<Long?>(null) }

    // The rest goes on (and beeps) while the library or another screen is open on top, and with the screen off.
    val restState by forma.app.ui.RestTimer.rest.collectAsState()
    val rest = restState?.takeIf { it.workoutId == workoutId }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rest) {
        while (rest != null) {
            now = System.currentTimeMillis()
            delay(200)
        }
    }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { tick = System.currentTimeMillis(); delay(1000) } }

    var finishing by remember { mutableStateOf(finishAsked) }
    var lastLogAt by remember { mutableLongStateOf(Long.MIN_VALUE / 2) }
    var undo by remember { mutableStateOf<Undo?>(null) }
    var removing by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<SetEntity?>(null) }
    var typing by remember { mutableStateOf(false) }
    var typingReps by remember { mutableStateOf(false) }
    var noting by remember { mutableStateOf(false) }
    var how by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    // A set of another exercise whose reserve is asked for.
    var asking by remember { mutableStateOf<SetEntity?>(null) }
    // During the rest: its card put aside to see the set (another exercise, the plates); the rest goes on.
    var peek by rememberSaveable { mutableStateOf(false) }
    // A stop of the line opened by the person: a done one stays open for a set more.
    var opened by rememberSaveable { mutableStateOf(false) }
    val program by repo.store.program.collectAsState(initial = null)
    var hintOff by remember { mutableStateOf(forma.app.ui.RestTimer.hintOff(context)) }
    val lastReport by produceState<Pair<List<SetEntity>, SlotReport?>?>(null, item.exerciseId) {
        value = repo.lastReport(item.exerciseId)?.takeIf { it.first.firstOrNull()?.workoutId != workoutId }
    }
    // The best one-rep estimate of this exercise before today: a set above it is a record, said right away.
    val best by produceState<Double?>(null, item.exerciseId) { value = repo.db.state().stat(item.exerciseId)?.best }

    val mine = doneBy[item.position].orEmpty()
    val n = mine.size
    val planned = item.prescription.sets
    val plusSet = item.prescription.top && n == planned - 1

    fun fieldsOf(i: LiftItem, x: SetInput) = Fields(x.weight, x.reps, x.rir, advice[keyOf(i)])

    /** Takes back what [u] did: the set (logged or deleted), the rest it started and the hints it changed. */
    fun takeBack(u: Undo) {
        undo = null
        if (u.startedRest) forma.app.ui.RestTimer.stop()
        inputs[u.position]?.let { x ->
            x.weight = u.before.weight
            x.reps = u.before.reps
            x.rir = u.before.rir
        }
        if (u.before.advice != null) advice[u.key] = u.before.advice else advice.remove(u.key)
        u.nextKey?.let { k -> if (u.nextBefore != null) advice[k] = u.nextBefore else advice.remove(k) }
        current = u.position
        peek = false
        scope.launch {
            u.setId?.let { repo.deleteSet(it) }
            u.deleted?.let { repo.db.sets().insert(it) }
        }
    }

    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        // Refused for good (twice, or turned off in the system's settings): the system answers «no» at once and shows
        // nothing, so the app's notification settings open, the one place left to turn them on (the audit of November:
        // «Разрешить» opened the alarms' page, or nothing at all).
        if (!granted && !notificationsAskable(context)) openNotificationSettings(context) else askExactAlarms(context)
    }

    // The set logged: one action for «Подход сделан» and for a set past the plan.
    val logSet: () -> Unit = logSet@{
        // A double tap of a sweaty finger is one set, not two.
        val tap = android.os.SystemClock.elapsedRealtime()
        if (tap - lastLogAt < 1500) return@logSet
        lastLogAt = tap
        // A hold still on the stopwatch: its seconds are the set's, as «Стоп» would have put them in the field
        // (none while still getting into position), and the stopwatch stops with the set.
        holdFrom?.let { from ->
            holdFrom = null
            heldSeconds(from, System.currentTimeMillis())?.let { inp.reps = max(1, it) }
        }
        // The advice reads the reserve on the person's own scale; the set is saved as rated.
        val doneSet = DoneSet(inp.weight, inp.reps, forma.core.strength.RirScale.correct(inp.rir, rirBias))
        val logged = item
        val key = keyOf(logged)
        val before = fieldsOf(logged, inp)
        val prior = mine.map(::corrected)
        val record = recordAfter(ex, logged.prescription, prior, doneSet, best, bw)
        // The next set goes by the sets as rated ([rated]), the same as when this screen is opened again.
        val asRated = mine.map(::rated) + DoneSet(inp.weight, inp.reps, inp.rir)
        scope.launch {
            val id = repo.logSet(workoutId, logged, inp.weight, inp.reps, inp.rir)
            // The next set, with the numbers already in the fields — or, the exercise done, on to the next one: the line
            // shows where the session went.
            val ns = Progression.nextSet(ex, logged.prescription, asRated, bw)
            val closes = n + 1 >= planned
            val nx = if (closes) nextOpen(plan.items, logged.position, ::count) else null
            val recordText = record?.let {
                "Рекорд. " + if (ex.load == LoadKind.EXTERNAL) "Около ${Texts.oneRm(ex, it)}${Texts.hand(ex)} на 1\u00A0раз. " else ""
            } ?: ""
            var nextKey: String? = null
            var nextBefore: Pair<String, Int>? = null
            if (ns != null) {
                inp.weight = ns.weight
                inp.reps = ns.reps
                advice[key] = recordText + Texts.nextSet(ex, ns) to ns.change
            } else {
                advice.remove(key)
                if (record != null) {
                    // Said on the next exercise's card, or, after the very last set, on the last one.
                    nextKey = nx?.let(::keyOf)
                    nextBefore = nextKey?.let { advice[it] }
                    advice[nextKey ?: key] = recordText.trim() to 0
                }
            }
            inp.rir = null
            // The very last set of the session: nothing to rest for.
            val lastOfAll = closes && nx == null
            // Rest from this set: how hard it was, how heavy, the exercise, how this person recovers.
            val restAdvice = forma.core.strength.RestAdvice.after(
                logged.slot.restSec, doneSet.reps, doneSet.rir, logged.prescription.rir, ex.compound, plan.deload, 0, logged.restOwn,
                target = if (logged.prescription.calibrate) null else logged.prescription.reps,
            )
            if (ns != null && ex.load != LoadKind.TIMED && !settings.autoRest) {
                // «Отдых 2:20.» without the reasons: «2:20: был запас» read as a time, and the verdict before it says it.
                // Only with no timer: the rest's own card counts the same time down.
                advice[key] = (advice[key]?.first ?: "") + " Отдых ${Ru.clock(restAdvice.sec)}." to ns.change
            }
            val startsRest = settings.autoRest && !lastOfAll
            if (startsRest) {
                forma.app.ui.RestTimer.start(context, workoutId, restAdvice.sec * 1000L, settings.beeps, settings.vibration)
            } else if (lastOfAll) forma.app.ui.RestTimer.stop()
            undo = Undo(System.currentTimeMillis(), logged.position, key, before, setId = id, startedRest = startsRest, nextKey = nextKey, nextBefore = nextBefore)
            peek = false
            opened = false
            if (nx != null) current = nx.position
        }
    }

    // The session as one line (Denis picked «Маршрут», 22 December): the exercises done above with their sets, the one
    // now open in its place, the ones ahead under it. Everything pressed is on the open card.
    val line = gymLine(program, w.templateId)
    fun complete(i: LiftItem) = count(i.position) >= i.prescription.sets
    val allDone = plan.items.all(::complete)
    // Every planned set done: the line ends in «Закончить тренировку» (23 November: it sat in a top bar that scrolls away).
    // A tap on a stop opens its exercise again for one set more.
    val showItem = !allDone || opened
    val at = if (showItem) plan.items.indexOf(item) else plan.items.size
    val rail = railAhead
    fun reached(i: Int) = i == at || plan.items.getOrNull(i)?.let(::complete) == true
    fun rail(i: Int) = if (reached(i) && reached(i + 1)) line.fill else rail
    // The rest is over, or put aside to look at the set: the set's card is open.
    val restOver by remember(rest) { derivedStateOf { rest != null && now >= rest.endAt } }
    val resting = rest != null && !restOver && !peek && showItem
    val fresh by remember { derivedStateOf { undo?.let { tick - it.at < UNDO_MS } == true } }
    // The set just done left unrated (Denis, 25 November: «нужно сделать напоминание … потому что можно забыть нажать»):
    // the last set of the session by time, whichever exercise it was (the screen moves on after an exercise's last set,
    // the one that matters most); gone once rated or once the next set is written.
    val unrated = sets.maxByOrNull { it.doneAt }?.takeIf { s ->
        s.rir == null && plan.items.firstOrNull { it.position == s.position }?.let { exerciseOf(it.exerciseId, stored, it).load != LoadKind.TIMED } == true
    }
    fun rate(s: SetEntity, v: Int) {
        val fixed = s.copy(rir = v)
        scope.launch { repo.updateSet(fixed) }
        // Of this exercise: the next set follows the rating; what was typed for it since stays.
        if (s.position == item.position) resume(inp, item, mine.map { if (it.id == fixed.id) fixed else it }, was = mine)
    }

    // The card in view, its button above the edge of the screen: after every set, a rest, another exercise. One stop
    // above it stays when there is room.
    val scroll = rememberScrollState()
    var viewport by remember { mutableIntStateOf(0) }
    var warmTop by remember { mutableIntStateOf(-1) }
    var card by remember { mutableStateOf(0 to 0) }
    val stopPx = with(LocalDensity.current) { 52.dp.roundToPx() }
    var placed by remember { mutableStateOf(false) }
    val warming = showItem && mine.isEmpty() && item.warmups.isNotEmpty() && "${keyOf(item)}:skip" !in warmMarks &&
        item.warmups.indices.any { "${keyOf(item)}:$it" !in warmMarks }
    LaunchedEffect(at, resting, card, viewport, warming) {
        val (top, bottom) = card
        if (viewport == 0 || bottom == 0) return@LaunchedEffect
        val from = if (warming && warmTop >= 0) warmTop else top
        val target = when {
            bottom - (from - stopPx) <= viewport -> from - stopPx
            bottom - from <= viewport || !warming -> bottom - viewport
            else -> from
        }.coerceAtLeast(0)
        if (placed) scroll.animateScrollTo(target) else scroll.scrollTo(target)
        placed = true
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val old = w.epochDay < today.toEpochDay()
        // A narrow phone or a large font: the time goes under the name, the name stays whole.
        val tight = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 340
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BackButton { nav.back() }
            Column(Modifier.weight(1f)) {
                BasicText(plan.title, style = T.title(22.sp), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 22.sp, stepSize = 0.5.sp))
                // Left open on an earlier day (a set or two, then the stadium and a break): said here, always in view, beside
                // the way to finish it. Another day's sets must not go into it unnoticed, and «168:04:10» said nothing of it.
                if (old) Text("Начата ${shortDate(java.time.LocalDate.ofEpochDay(w.epochDay))}", style = T.secondary(15.sp))
                else if (tight) SessionClock { tick - w.startedAt }
            }
            if (!old && !tight) SessionClock { tick - w.startedAt }
            LineButton("Закончить", { finishing = true }, darkCard, quiet = true, height = 46.dp)
        }
        Column(
            Modifier.weight(1f).onSizeChanged { viewport = it.height }.verticalScroll(scroll).padding(horizontal = 20.dp)
                .navigationBarsPadding().padding(top = 4.dp, bottom = 20.dp),
        ) {
            ScreenHint(Hints.WORKOUT, Hints.WORKOUT_TEXT)
            // «Тренировка полегче», not «Лёгкая неделя»: the same banner shows on a «Так себе» day and on legs 0–3 days before a race.
            if (plan.deload) Banner(plan.why ?: "Тренировка полегче: меньше подходов, вес легче. Не доводи до отказа.", F.c.warn, Modifier.padding(bottom = 8.dp))

            @Composable fun openCard(above: Color?, below: Color?) {
                val where = Modifier.onPlaced { c -> c.positionInParent().y.roundToInt().let { y -> card = y to y + c.size.height } }
                if (resting && rest != null) {
                    // The end of the rest with the screen off needs notifications and, on Android 12+, exact alarms.
                    val blocked = !forma.app.ui.RestTimer.notificationsAllowed(context) || !forma.app.ui.RestTimer.exactAllowed(context)
                    RestCard(
                        { rest.endAt - now }, rest.totalMs, item.name, if (n < planned) "Подход ${n + 1} из $planned" else "Дополнительный подход", Texts.weightReps(ex, inp.weight, inp.reps), line, above, below, where,
                        // Left unrated, the question under it says so itself.
                        advice = advice[keyOf(item)]?.takeIf { unrated == null || it.second != 0 || it.first.startsWith("Рекорд") }?.first,
                        plates = if (ex.equipment == Equipment.BARBELL && ex.bar != null && inp.weight > ex.bar!!) ({ PlatesRow(inp.weight, ex.bar!!, darkCard) }) else null,
                        unrated = unrated != null, onRate = { v -> unrated?.let { rate(it, v) } },
                        onUndo = undo?.takeIf { it.setId != null }?.let { u -> { takeBack(u) } },
                        onShowSet = { peek = true },
                        onMore = { forma.app.ui.RestTimer.adjust(context, 30_000, settings.beeps, settings.vibration) },
                        onSkip = { forma.app.ui.RestTimer.stop() },
                        ask = if (blocked && !hintOff) ({
                            Column(Modifier.padding(top = 12.dp)) {
                                Text("Чтобы слышать конец отдыха с выключенным экраном, разреши уведомления и будильники.", style = T.secondary(15.sp))
                                Row {
                                    TextButton({
                                        if (!forma.app.ui.RestTimer.notificationsAllowed(context)) {
                                            notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                        } else askExactAlarms(context)
                                    }) { Text("Разрешить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
                                    TextButton({
                                        hintOff = true
                                        forma.app.ui.RestTimer.setHintOff(context)
                                    }) { Text("Не надо", style = T.body(15.sp)) }
                                }
                            }
                        }) else null,
                    )
                    return
                }
                LineCard(line, above, below, where) {
                    val p = item.prescription
                    val timed = ex.load == LoadKind.TIMED
                    Row(Modifier.heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FitTitle(titleText(item.name), T.title(26.sp).copy(color = line.ink, lineHeight = 30.sp), Modifier.weight(1f))
                        Box {
                            var menu by remember(item.position) { mutableStateOf(false) }
                            Box(
                                Modifier.offset(x = 10.dp).size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Ещё") { menu = true },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Ic.more, "Ещё", tint = line.ink, modifier = Modifier.size(22.dp)) }
                            androidx.compose.material3.DropdownMenu(menu, { menu = false }, containerColor = F.c.surface2) {
                                @Composable fun row(text: String, act: () -> Unit) =
                                    androidx.compose.material3.DropdownMenuItem({ Text(text, style = T.body(16.sp)) }, { menu = false; act() })
                                row("Как делать") { how = true }
                                // Before the first set: another exercise in its place (the sets belong to the exercise).
                                if (mine.isEmpty()) row("Заменить упражнение") { nav.push(Screen.Library(forma.app.ui.LibraryMode.SwapInWorkout(workoutId, item.position, item.exerciseId))) }
                                row(if (note == null) "Добавить заметку" else "Изменить заметку") { noting = true }
                                if (mine.isEmpty() && plan.items.size > 1) row("Убрать упражнение") { removing = item.position }
                            }
                        }
                    }
                    // The set, and at its right what is passing: a set just taken back, the rest still going or run over.
                    NameValue(
                        Modifier.heightIn(min = 40.dp),
                        name = {
                            Text(
                                if (n < planned) "Подход ${n + 1} из $planned" else "Дополнительный подход",
                                style = T.body(17.sp, FontWeight.Bold).copy(color = line.ink),
                            )
                        },
                        value = {
                            val u = undo
                            when {
                                u != null && fresh -> CardLink(if (u.deleted != null) "Вернуть подход" else "Отменить подход", line) { takeBack(u) }
                                rest != null -> RestLeft({ rest.endAt - now }, line) { if (restOver) forma.app.ui.RestTimer.stop() else peek = false }
                            }
                        },
                    )
                    // Where to stop, said once: the last set's own rule in place of the usual one.
                    val rule = when {
                        p.phase == forma.core.strength.Phase.TEST -> "Проверка максимума. После разминки по 1 разу: " +
                            p.attempts.orEmpty().joinToString(", потом ") { Texts.weight(ex, it) } +
                            ". Между попытками 3–5\u00A0минут, со страховкой. Отмечай только удачную. Если попытка пошла тяжело или не вышла, на этом всё."
                        n >= planned -> ""
                        // Why it is short, said before its first set; where to stop, at every one.
                        p.phase == forma.core.strength.Phase.TAPER ->
                            (if (mine.isEmpty()) "Скоро проверка максимума. Подходов вдвое меньше, вес тот же. " else "") + prescriptionRest(p, timed)
                        p.calibrate -> (if (mine.isEmpty()) Texts.startWith(ex, inp.weight) + ". " else "") + "Стоп, когда можешь ещё\u00A0${p.rir}, но не больше 15\u00A0раз."
                        plusSet -> lastSetRule(p)
                        else -> prescriptionRest(p, timed)
                    }
                    if (rule.isNotEmpty()) Text(Ru.glue(rule), style = T.body(16.sp).copy(color = line.ink))
                    Spacer(Modifier.height(4.dp))
                    val last = lastReport
                    // The last set of the exercise before, left unrated: with no rest's card (its timer off, or the rest
                    // over) nothing else would ask of it.
                    if (unrated != null && unrated !in mine) plan.items.firstOrNull { it.position == unrated.position }?.let { b ->
                        CardRow("Отметь запас: ${b.name}", setsLine(exerciseOf(b.exerciseId, stored, b), listOf(unrated.weight to unrated.reps)), line, "Отметить запас") { asking = unrated }
                    }
                    when {
                        mine.isNotEmpty() -> CardRow(if (unrated != null && unrated in mine) "Отметь запас" else "Сделано", setsLine(ex, mine.map { it.weight to it.reps }), line, "Исправить подход") {
                            if (unrated != null && unrated in mine) editing = unrated else if (mine.size == 1) editing = mine.first() else picking = true
                        }
                        // Each weight with the sets done at it, as the summary writes them. A lighter session says so, or «72,5»
                        // next to today's «82,5» reads as +10 kg at once.
                        last != null && p.phase != forma.core.strength.Phase.TEST -> CardRow(
                            if (last.second?.outcome == forma.core.strength.Outcome.Deload) "В прошлый раз, полегче" else "В прошлый раз",
                            setsLine(ex, last.first.map { it.weight to it.reps }), line,
                        )
                        // A new exercise: how it is done, one tap away and in sight.
                        p.calibrate -> CardRow("Как делать", null, line, "Показать") { how = true }
                    }
                    if (ex.equipment == Equipment.BARBELL && ex.bar != null && inp.weight > ex.bar!!) PlatesRow(inp.weight, ex.bar!!, line)
                    // The person's own note on the exercise: the seat, the grip — what is forgotten from one week to the next.
                    if (note != null) CardRow(note, null, line, "Изменить заметку") { noting = true }
                    // Help is a band or the gravitron, and not every gym has one: what to do without it.
                    if (ex.assisted && (p.weight ?: 0.0) < 0 && mine.isEmpty()) Text(
                        "Помощь даёт гравитрон или резинка. Если их нет, " +
                            (if (ex.pattern == forma.core.model.Pattern.VERTICAL_PULL) "подойдёт тяга верхнего блока" else "подойдут обратные отжимания от скамьи") + ". " +
                            "Когда сможешь 5 раз без помощи, план её уберёт.",
                        style = T.body(15.sp).copy(color = line.ink),
                    )
                    // Why the weight in the fields changed; that it stays the rest's card said already.
                    advice[keyOf(item)]?.takeIf { it.second != 0 || !settings.autoRest || it.first.startsWith("Рекорд") }?.let { (text, _) ->
                        Text(Ru.glue(text), style = T.body(15.sp, FontWeight.SemiBold).copy(color = line.ink), modifier = Modifier.padding(top = 2.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    val repsText = inp.reps.toString()
                    val repsUnit = if (timed) "сек" else "раз"
                    val repsSlot = StepperSlot(maxOf(repsText, "00", compareBy { it.length }), repsUnit) { m ->
                        Stepper(
                            repsText, repsUnit,
                            { inp.reps = max(1, inp.reps - if (timed) 5 else 1) },
                            { inp.reps += if (timed) 5 else 1 }, m, "Меньше повторов", "Больше повторов",
                            onLongValue = { typingReps = true }, paint = line,
                        )
                    }
                    if (timed) {
                        StepperGroup(listOf(repsSlot))
                        Spacer(Modifier.height(10.dp))
                        // A plank held to the stopwatch: the seconds go into the field. A stopwatch of its own for each
                        // exercise at its place: one started on a plank does not carry over to the side plank.
                        androidx.compose.runtime.key(keyOf(item)) {
                            HoldTimer(p.reps, holdFrom, settings.beeps, settings.vibration, line, { holdFrom = it }) { inp.reps = max(1, it) }
                        }
                    } else {
                        // Assisted pull-ups and dips go below zero: negative weight is help from a machine or band.
                        val lowest = if (ex.assisted) -Progression.maxAssist(ex, bw) else 0.0
                        val weightText = Ru.kg(kotlin.math.abs(inp.weight))
                        val weightUnit = when {
                            inp.weight < 0 -> "помощь, кг"
                            ex.load == LoadKind.BODYWEIGHT_PLUS -> "доп. кг"
                            // Not «кг ×2»: next to the reps it read as «× 2 reps».
                            ex.perHand -> "кг в руке"
                            else -> "кг"
                        }
                        // Sized for "102,5" and the longest unit this exercise can show, not for today's number.
                        val weightSlot = StepperSlot(maxOf(weightText, "000,0", compareBy { it.length }), if (ex.assisted) "помощь, кг" else weightUnit) { m ->
                            Stepper(
                                weightText, weightUnit,
                                { inp.weight = max(lowest, gridDown(ex, inp.weight)) }, { inp.weight = gridUp(ex, inp.weight) }, m,
                                "Меньше вес", "Больше вес", onLongValue = { typing = true }, paint = line,
                            )
                        }
                        StepperGroup(listOf(weightSlot, repsSlot))
                        Text("Сколько ещё можешь?", style = T.body(15.sp, FontWeight.SemiBold).copy(color = line.ink), modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                        ReservePicks(inp.rir, line) { inp.rir = it }
                    }
                    Spacer(Modifier.height(12.dp))
                    LineButton(if (n < planned) "Подход сделан" else "Ещё подход", logSet, line, Modifier.fillMaxWidth(), height = 58.dp)
                }
            }

            plan.items.forEachIndexed { i, it2 ->
                val above = if (i == 0) null else rail(i - 1)
                if (i == at) androidx.compose.runtime.key(keyOf(item)) {
                    // Warm-up: before the first working set, ticked off or skipped — not working sets, so not counted.
                    val warm = mine.isEmpty() && item.warmups.isNotEmpty()
                    if (warm) Column(Modifier.onPlaced { warmTop = it.positionInParent().y.roundToInt() }) {
                        val skipKey = "${keyOf(item)}:skip"
                        WarmUpStops(
                            item, ex, item.warmups.indices.filter { "${keyOf(item)}:$it" in warmMarks }.toSet(), skipKey in warmMarks, line, above,
                            onTick = { k -> "${keyOf(item)}:$k".let { if (it in warmMarks) warmMarks.remove(it) else warmMarks.add(it) } },
                            onAll = { item.warmups.indices.map { "${keyOf(item)}:$it" }.filter { it !in warmMarks }.let { warmMarks.addAll(it) } },
                            onSkip = { warmMarks.add(skipKey) },
                            onBack = { warmMarks.removeAll { it.startsWith("${keyOf(item)}:") } },
                        )
                    } else if (mine.isEmpty() && item.noWarmUp != null) Text(
                        item.noWarmUp, style = T.secondary(15.sp), modifier = Modifier.fillMaxWidth().onLine(above, above).padding(start = 38.dp, top = 6.dp, bottom = 6.dp),
                    )
                    openCard(if (warm) line.fill else above, rail(i))
                } else {
                    val done = complete(it2)
                    val c = count(it2.position)
                    Stop(
                        it2.name,
                        when {
                            done -> setsLine(exerciseOf(it2.exerciseId, stored, it2), doneBy[it2.position].orEmpty().map { it.weight to it.reps })
                            c > 0 -> "$c из ${it2.prescription.sets}"
                            else -> prescriptionShort(it2.prescription.sets, it2.prescription.reps, it2.prescription.weight, it2.exerciseId)
                        },
                        mark = if (done || c > 0) line.fill else ringAhead, hole = if (done) line.ink else F.c.bg, above = above, below = rail(i),
                        text = if (done || c > 0) F.c.text else F.c.text2, ticked = done,
                        onClick = { current = it2.position; opened = true; peek = true }, onClickLabel = "Открыть упражнение",
                    )
                }
            }
            if (allDone) LineCard(line, rail(plan.items.lastIndex), rail, if (showItem) Modifier else Modifier.onPlaced { c -> c.positionInParent().y.roundToInt().let { y -> card = y to y + c.size.height } }) {
                NameValue(
                    Modifier.heightIn(min = 44.dp), name = { Text("Всё сделано", style = T.title(26.sp).copy(color = line.ink)) },
                    value = { undo?.takeIf { it.setId != null }?.let { u -> CardLink("Отменить подход", line) { takeBack(u) } } },
                )
                advice[keyOf(item)]?.first?.takeIf { it.startsWith("Рекорд") }?.let { Text(Ru.glue(it), style = T.body(16.sp).copy(color = line.ink)) }
                if (unrated != null) RateLast(line) { v -> rate(unrated, v) }
                Spacer(Modifier.height(12.dp))
                LineButton("Закончить тренировку", { finishing = true }, line, Modifier.fillMaxWidth(), height = 58.dp)
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).drawBehind {
                    val c = Offset(12.dp.toPx(), size.height / 2)
                    drawLine(rail, Offset(c.x, 0f), Offset(c.x, c.y - 12.dp.toPx()), 8.dp.toPx())
                }.clickable { nav.push(Screen.Library(forma.app.ui.LibraryMode.AddToWorkout(workoutId))) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { Icon(Ic.plus, null, tint = F.c.text2, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(14.dp))
                Text("Добавить упражнение", style = T.body(15.sp, FontWeight.Medium).copy(color = F.c.text2))
            }
        }
    }

    // The exercise to show once the one at [pos] is gone: the next unfinished one, else any other.
    fun nextAfterRemoving(pos: Int): Int =
        nextOpen(plan.items, pos, ::count)?.position ?: plan.items.firstOrNull { it.position != pos }?.position ?: -1
    removing?.let { pos ->
        val target = plan.items.firstOrNull { it.position == pos }
        // "For good" only for an exercise that comes from the plan (not one added to this session).
        val fromPlan by produceState(false, workoutId, pos) { value = repo.inPlan(workoutId, pos) }
        if (target == null) {
            removing = null
        } else {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { removing = null },
                containerColor = F.c.surface,
                title = { Text("Убрать «${target.name}»?", style = T.title(20.sp)) },
                text = {
                    Text(
                        if (fromPlan) "Только сегодня или из плана насовсем. Вернуть можно на экране «План»."
                        else "Упражнение уйдёт из этой тренировки.",
                        style = T.secondary(14.sp),
                    )
                },
                confirmButton = {
                    Column(horizontalAlignment = Alignment.End) {
                        if (fromPlan) {
                            TextButton({
                                removing = null
                                current = nextAfterRemoving(pos)
                                scope.launch { repo.removeFromWorkout(workoutId, pos, forever = true) }
                            }) { Text("Из плана насовсем", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.bad)) }
                        }
                        TextButton({
                            removing = null
                            current = nextAfterRemoving(pos)
                            scope.launch { repo.removeFromWorkout(workoutId, pos, forever = false) }
                        }) { Text("Только сегодня", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
                        TextButton({ removing = null }) { Text("Отмена", style = T.body(15.sp)) }
                    }
                },
            )
        }
    }

    if (finishing) {
        // Left open after the last set (off to the stadium): the time is counted to the last set, said so.
        val nowMs = System.currentTimeMillis()
        val lastSetAt = sets.maxOfOrNull { it.doneAt }
        val end = forma.app.data.TrainingRepository.liftEnd(w.startedAt, lastSetAt, nowMs)
        FinishDialog(
            hasSets = sets.isNotEmpty(),
            notStarted = plan.items.filter { count(it.position) == 0 }.map { it.name },
            endNote = if (lastSetAt != null && end != nowMs) {
                "Время тренировки посчитано до ${timeOfDay(end)}, по последнему подходу."
            } else null,
            onDismiss = { finishing = false },
            onCancelWorkout = {
                finishing = false
                forma.app.ui.RestTimer.stop()
                scope.launch { repo.cancelWorkout(workoutId); nav.back() }
            },
            onFinish = { rpe ->
                finishing = false
                forma.app.ui.RestTimer.stop()
                scope.launch {
                    repo.finishLift(workoutId, rpe)
                    nav.replaceTop(Screen.LiftDone(workoutId))
                }
            },
        )
    }
    editing?.let { s ->
        EditSetDialog(
            s, ex, onDismiss = { editing = null },
            onSave = { fixed ->
                editing = null
                scope.launch { repo.updateSet(fixed) }
                // The next set follows the sets as they are now; what was typed or picked for it stays.
                resume(inp, item, mine.map { if (it.id == fixed.id) fixed else it }, was = mine)
            },
            onDelete = {
                editing = null
                val before = fieldsOf(item, inp)
                scope.launch { repo.deleteSet(s.id) }
                resume(inp, item, mine.filter { it.id != s.id }, was = mine)
                undo = Undo(System.currentTimeMillis(), item.position, keyOf(item), before, deleted = s)
            },
        )
    }
    asking?.let { s ->
        plan.items.firstOrNull { it.position == s.position }?.let { b ->
            RateDialog(b.name, setsLine(exerciseOf(b.exerciseId, stored, b), listOf(s.weight to s.reps)), { asking = null }) { v -> asking = null; rate(s, v) }
        }
    }
    if (picking) SetsDialog(item.name, ex, mine, { picking = false }) { picking = false; editing = it }
    if (how) HowDialog(item, ex) { how = false }
    if (typing) {
        WeightDialog(inp.weight, ex.assisted, onDismiss = { typing = false }) { inp.weight = it; typing = false }
    }
    if (typingReps) {
        RepsDialog(inp.reps, ex.load == LoadKind.TIMED, onDismiss = { typingReps = false }) { inp.reps = it; typingReps = false }
    }
    if (noting) {
        NoteDialog(note.orEmpty(), item.name, onDismiss = { noting = false }) { text ->
            noting = false
            val id = item.exerciseId
            scope.launch { repo.updateSettings { s -> s.copy(notes = if (text.isBlank()) s.notes - id else s.notes + (id to text.trim())) } }
        }
    }
}

/** "18:40" on this phone's clock. */
private fun timeOfDay(ms: Long): String {
    val t = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
    return "%d:%02d".format(t.hour, t.minute)
}

/** The system screen where exact alarms are allowed (Android 12+); nothing to ask before that. */
private fun askExactAlarms(context: android.content.Context) {
    if (android.os.Build.VERSION.SDK_INT < 31 || forma.app.ui.RestTimer.exactAllowed(context)) return
    runCatching {
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** The activity behind [context]: what Compose hands over can be a wrapper of it. */
private fun activityOf(context: android.content.Context?): android.app.Activity? = when (context) {
    is android.app.Activity -> context
    is android.content.ContextWrapper -> activityOf(context.baseContext)
    else -> null
}

/** The system would still show its own question on notifications: refused once at most, not for good. */
private fun notificationsAskable(context: android.content.Context): Boolean {
    val activity = activityOf(context) ?: return false
    return androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, android.Manifest.permission.POST_NOTIFICATIONS)
}

/** The app's own notification settings; its page in the system's settings where a phone does not open those. */
private fun openNotificationSettings(context: android.content.Context) {
    val own = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
    val app = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
    listOf(own, app).firstOrNull { runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}

/** "How many more reps could you do": 0–4 and 5+, tap again to clear. */
@Composable
private fun RirChips(value: Int?, onChange: (Int?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (0..5).forEach { v ->
            Chip(if (v == 5) "5+" else "$v", value == v, { onChange(if (value == v) null else v) }, Modifier.weight(1f), minWidth = 0.dp)
        }
    }
}

/** How long the session has gone, by itself: it ticks every second, the screen need not. */
@Composable
private fun SessionClock(ms: () -> Long) = NumText(Ru.clock((ms() / 1000).toInt().coerceAtLeast(0)), style = T.number(15.sp, FontWeight.Medium).copy(color = F.c.text2))

/** A small way out in words at the right of a card's row. */
@Composable
private fun CardLink(text: String, paint: LinePaint, onClick: () -> Unit) = Text(
    text, style = T.body(15.sp, FontWeight.SemiBold).copy(color = paint.ink),
    modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
)

/** The rest on the set's card: how much is left (a tap goes back to it), then how long it has run over, said and not warned about (a tap puts it away). */
@Composable
private fun RestLeft(leftMs: () -> Long, paint: LinePaint, onClick: () -> Unit) {
    val left = leftMs()
    CardLink("Отдых " + if (left <= 0) "+" + Ru.clock((-left / 1000).toInt()) else Ru.clock(((left + 999) / 1000).toInt()), paint, onClick)
}

/**
 * A hold (plank) to the stopwatch: "3, 2, 1", then the seconds count up, with a signal at [target]; "Стоп" puts the
 * seconds held into the field. [startAt]: when it was started, null while it is not going — kept by the screen, told of
 * a start or a stop by [onStartAt], so that «Подход сделан» can take the seconds held as well.
 */
@Composable
private fun HoldTimer(target: Int, startAt: Long?, beep: Boolean, vibrate: Boolean, paint: LinePaint, onStartAt: (Long?) -> Unit, onDone: (Int) -> Unit) {
    val context = LocalContext.current
    // From now, not from 0: a stopwatch still going when the screen comes back (a turn of the phone) shows its time at once.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val s = startAt
    LaunchedEffect(s) {
        var signalled = false
        while (s != null) {
            now = System.currentTimeMillis()
            if (!signalled && now - s - HOLD_LEAD_MS >= target * 1000L) {
                signalled = true
                forma.app.run.Feedback.restOver(context, beep, vibrate)
            }
            delay(100)
        }
    }
    if (s == null) {
        LineButton("Засечь время", { now = System.currentTimeMillis(); onStartAt(now) }, paint, Modifier.fillMaxWidth(), quiet = true, height = 50.dp)
        return
    }
    val ms = now - s
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ms < HOLD_LEAD_MS) {
            Text("Приготовься: ${(HOLD_LEAD_MS - ms + 999) / 1000}", style = T.title(20.sp).copy(color = paint.ink), modifier = Modifier.weight(1f))
            LineButton("Отмена", { onStartAt(null) }, paint, quiet = true, height = 50.dp)
        } else {
            val held = ((ms - HOLD_LEAD_MS) / 1000).toInt()
            NumText(
                "${Ru.clock(held)} из ${Ru.clock(target)}",
                style = T.number(22.sp).copy(color = paint.ink), modifier = Modifier.weight(1f),
            )
            LineButton("Стоп", { onDone(held); onStartAt(null) }, paint, quiet = true, height = 50.dp)
        }
    }
}

/** Seconds to get into position before a hold starts counting. */
private const val HOLD_LEAD_MS = 3_000L

/** Whole seconds held at [now] on a stopwatch started at [startAt], as it shows them; null while still getting into position. */
private fun heldSeconds(startAt: Long, now: Long): Int? = (now - startAt - HOLD_LEAD_MS).takeIf { it >= 0 }?.let { (it / 1000).toInt() }

/** The effort of the whole session: none chosen until the person picks one (a default would be counted as theirs). */
@Composable
private fun FinishDialog(
    hasSets: Boolean, notStarted: List<String>, endNote: String?,
    onDismiss: () -> Unit, onCancelWorkout: () -> Unit, onFinish: (Int) -> Unit,
) {
    var rpe by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text(if (hasSets) "Насколько тяжело было?" else "Ни одного подхода", style = T.title(20.sp)) },
        text = {
            if (hasSets) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { v -> Chip("$v", rpe == v, { rpe = v }, Modifier.weight(1f), minWidth = 0.dp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (6..10).forEach { v -> Chip("$v", rpe == v, { rpe = v }, Modifier.weight(1f), minWidth = 0.dp) }
                    }
                    val chosen = rpe
                    Text(
                        if (chosen != null) Texts.RPE.first { it.first == chosen }.second else "Выбери оценку",
                        style = T.body(15.sp, FontWeight.Bold).copy(color = if (chosen != null) F.c.text else F.c.text3),
                    )
                    if (notStarted.isNotEmpty()) {
                        Text(
                            "Не начаты: ${notStarted.joinToString(", ")}.",
                            style = T.secondary(13.sp).copy(color = F.c.warn),
                        )
                    }
                    endNote?.let { Text(it, style = T.secondary(13.sp)) }
                }
            } else {
                Text("Удалить начатую тренировку? Прогресс не изменится.", style = T.secondary(14.sp))
            }
        },
        confirmButton = {
            val chosen = rpe
            if (hasSets) {
                TextButton({ if (chosen != null) onFinish(chosen) }, enabled = chosen != null) {
                    Text("Сохранить", style = T.body(15.sp, FontWeight.Bold).copy(color = if (chosen != null) F.c.accent else F.c.text3))
                }
            } else TextButton(onCancelWorkout) { Text("Удалить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.bad)) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Продолжить тренировку", style = T.body(15.sp)) } },
    )
}

/**
 * Weight typed as a number. For assisted exercises the number is how much help (shown without a minus) or how much
 * extra weight, chosen next to it: typing "15" for 15 kg of help must not log 15 kg on a belt.
 */
@Composable
private fun SignedWeightField(text: String, onText: (String) -> Unit, assisted: Boolean, help: Boolean, onHelp: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (assisted) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("помощь", help, { onHelp(true) }, Modifier.weight(1f), minWidth = 0.dp)
                Chip("доп. вес", !help, { onHelp(false) }, Modifier.weight(1f), minWidth = 0.dp)
            }
        }
        NumberField(text, onText, if (assisted && help) "Помощь" else "Вес", "кг")
    }
}

/** The typed value with the sign the choice gives it (help is negative weight); null when it is not a number. */
private fun signed(text: String, assisted: Boolean, help: Boolean): Double? {
    val v = parseNum(text)?.let { kotlin.math.abs(it) } ?: return null
    return if (assisted && help) -v else v
}

/** A logged set put right; deleting it is a separate small action, taken back with "Отменить" like a set logged. */
@Composable
private fun EditSetDialog(s: SetEntity, ex: forma.core.model.Exercise, onDismiss: () -> Unit, onSave: (SetEntity) -> Unit, onDelete: () -> Unit) {
    val load = ex.load
    var weight by remember { mutableStateOf(Ru.kg(kotlin.math.abs(s.weight))) }
    var help by remember { mutableStateOf(s.weight < 0) }
    var reps by remember { mutableStateOf(s.reps.toString()) }
    var rir by remember { mutableStateOf(s.rir) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text("Исправить подход", style = T.title(20.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (load != LoadKind.TIMED) SignedWeightField(weight, { weight = it }, ex.assisted, help, { help = it })
                NumberField(reps, { reps = it }, if (load == LoadKind.TIMED) "Секунды" else "Повторы", keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
                if (load != LoadKind.TIMED) {
                    Text("Сколько повторов ещё оставалось?", style = T.secondary(13.sp))
                    RirChips(rir) { rir = it }
                }
                Text(
                    "Удалить подход", style = T.body(14.sp).copy(color = F.c.bad),
                    modifier = Modifier.clickable(onClickLabel = "Удалить подход", onClick = onDelete).padding(vertical = 6.dp),
                )
            }
        },
        confirmButton = {
            TextButton({
                onSave(s.copy(weight = signed(weight, ex.assisted, help) ?: s.weight, reps = reps.toIntOrNull()?.coerceAtLeast(0) ?: s.reps, rir = rir))
            }) { Text("Сохранить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Отмена", style = T.body(15.sp)) } },
    )
}

@Composable
private fun WeightDialog(value: Double, assisted: Boolean, onDismiss: () -> Unit, onSet: (Double) -> Unit) {
    var text by remember { mutableStateOf(Ru.kg(kotlin.math.abs(value))) }
    var help by remember { mutableStateOf(value < 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text("Вес", style = T.title(20.sp)) },
        text = { SignedWeightField(text, { text = it }, assisted, help, { help = it }) },
        confirmButton = { TextButton({ signed(text, assisted, help)?.let(onSet) ?: onDismiss() }) { Text("Готово", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена", style = T.body(15.sp)) } },
    )
}

/** Reps (or seconds of a hold) typed as a number: a long press on the value, like the weight. */
@Composable
private fun RepsDialog(value: Int, timed: Boolean, onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    var text by remember { mutableStateOf(value.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text(if (timed) "Секунды" else "Повторы", style = T.title(20.sp)) },
        text = { NumberField(text, { text = it }, if (timed) "Сколько секунд" else "Сколько повторов", keyboard = androidx.compose.ui.text.input.KeyboardType.Number) },
        confirmButton = {
            TextButton({ text.trim().toIntOrNull()?.takeIf { it in 1..999 }?.let(onSet) ?: onDismiss() }) {
                Text("Готово", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Отмена", style = T.body(15.sp)) } },
    )
}

/** A short note on the exercise, kept for every session: the seat, the grip, the machine's number. */
@Composable
private fun NoteDialog(value: String, name: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = F.c.surface,
        title = { Text("Заметка", style = T.title(20.sp)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(text, { text = it }, "Будет в каждой тренировке, где есть «$name»", placeholder = "сиденье 4, хват шире", maxLength = 80)
                if (value.isNotEmpty()) Text("Пустая заметка удаляется.", style = T.secondary(13.sp))
            }
        },
        confirmButton = { TextButton({ onSave(text) }) { Text("Сохранить", style = T.body(15.sp, FontWeight.Bold).copy(color = F.c.accent)) } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена", style = T.body(15.sp)) } },
    )
}

/** Where to stop: «Стоп, когда можешь ещё 2.»; nothing for a hold ([timed]). The last set has its own ([lastSetRule]). */
internal fun prescriptionRest(p: forma.core.strength.Prescription, timed: Boolean): String = when {
    timed -> ""
    p.rir <= 0 -> "До отказа."
    else -> "Стоп, когда можешь ещё\u00A0${p.rir}."
}

/**
 * The last («+») set's rule in place of the usual one: «8 раз или больше. Стоп, когда можешь ещё 1.» Two left only on
 * legs with a hard run within two days, so «Скоро тяжёлый бег» then is true.
 */
fun lastSetRule(p: forma.core.strength.Prescription): String =
    "${p.reps}\u00A0${Ru.plural(p.reps, "раз", "раза", "раз")} или больше. Стоп, когда можешь ещё\u00A0${p.topRir}." +
        if (p.topRir >= 2) " Побереги ноги, скоро тяжёлый бег." else ""
