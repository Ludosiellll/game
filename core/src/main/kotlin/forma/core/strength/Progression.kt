package forma.core.strength

import forma.core.floorTo
import forma.core.model.Exercise
import forma.core.model.LoadKind
import forma.core.roundTo
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

@Serializable
enum class SlotRole { MAIN, SECONDARY, ACCESSORY }

/** One exercise inside a workout template: how many sets, which rep range, how far from failure. */
@Serializable
data class SlotSpec(
    val exerciseId: String,
    val sets: Int,
    val repMin: Int,
    val repMax: Int,
    /** Reps in reserve to aim for on working sets. */
    val rir: Int,
    val restSec: Int,
    val role: SlotRole,
    /** Load jump when the top of the range is reached; null — the exercise's own step. */
    val increment: Double? = null,
) {
    val key: String get() = "$exerciseId@$repMin-$repMax"
}

/**
 * Progress of one exercise in one rep range. [weight] is the working load in kg
 * (extra weight for body-weight exercises; null until the first session calibrates it).
 */
@Serializable
data class SlotState(
    val weight: Double? = null,
    val reps: Int,
    /** Sessions in a row that ended without progress. */
    val stalls: Int = 0,
    /** Sessions in a row clearly below the target. */
    val misses: Int = 0,
    val sessions: Int = 0,
    /** Linear phase: while it lasts, a novice adds weight after every successful session (ends at the first real stall). */
    val linear: Boolean = true,
    /** Successful sessions in a row with nothing to spare on the "+" set: the weight is being consolidated. */
    val steady: Int = 0,
    /** Weight before the last cut (Reduce/Reset) and the first-set reps that led to it. */
    val cutFrom: Double? = null,
    val cutReps: Int? = null,
) {
    companion object {
        fun fresh(spec: SlotSpec) = SlotState(reps = spec.repMin)
    }
}

@Serializable
/**
 * The kind of a session for one exercise: as usual, a lighter week, the days before a goal's date (half the sets, the
 * weight kept, no "+" set), or the goal's test itself (warm-ups and single attempts). The last two leave the progress as
 * it was: they serve the test, not the next weight.
 */
enum class Phase { NORMAL, DELOAD, TAPER, TEST }

/** What to do today for one exercise. */
@Serializable
data class Prescription(
    val weight: Double?,
    val reps: Int,
    val sets: Int,
    val rir: Int,
    /** First time: find the working weight — sets of as many reps as cleanly possible with 1–2 in reserve. */
    val calibrate: Boolean,
    /** Suggested starting point for calibration. */
    val startHint: Double? = null,
    val phase: Phase = Phase.NORMAL,
    /** The last set is "[reps]+": the target, then more while it goes well, stopping with [topRir] reps in reserve. */
    val top: Boolean = false,
    /** The first week of a block: a rep more in reserve than the plan's; a session short of the target is not a miss. */
    val intro: Boolean = false,
    /**
     * Reps left in reserve at the end of the "+" set: 1, or 2 on the legs a day or two before a hard run (legs fresher
     * for it). Its spare reps count the same either way, so the weights grow as fast.
     */
    val topRir: Int = 1,
    /** The test of the max ([Phase.TEST]): each attempt's weight at one rep, the first one is [weight]. */
    val attempts: List<Double>? = null,
    /**
     * Back after a break ([Progression.layoffFactor]): the weight the break made lighter, before a lighter session's own
     * cut. A session that keeps the progress (a lighter one, the taper, the test) goes on from it: it is the last time
     * done, so the break no longer counts next time — kept as before the break, five weeks ill and a lighter first
     * session back asked the full weight from before the illness three days later (+25 %).
     */
    val afterBreak: Double? = null,
)

/** A working set as logged. [rir] is optional self-report. */
@Serializable
data class DoneSet(val weight: Double, val reps: Int, val rir: Int? = null)

/** Why the next target changed. The UI turns these into short sentences. */
@Serializable
sealed interface Outcome {
    @Serializable data class Calibrated(val weight: Double, val reps: Int) : Outcome
    @Serializable data class AddReps(val weight: Double, val from: Int, val to: Int) : Outcome
    /** Missed the reps: the target comes down within the range, the weight stays. */
    @Serializable data class LowerReps(val weight: Double, val from: Int, val to: Int) : Outcome
    @Serializable data class AddWeight(val from: Double, val to: Double, val reps: Int) : Outcome
    @Serializable data class Jump(val from: Double, val to: Double, val reps: Int) : Outcome
    @Serializable data class Hold(val weight: Double, val reps: Int, val reason: HoldReason) : Outcome
    @Serializable data class Reduce(val from: Double, val to: Double, val reps: Int) : Outcome
    @Serializable data class Reset(val from: Double, val to: Double, val reps: Int) : Outcome
    @Serializable data object NotDone : Outcome
    @Serializable data object Deload : Outcome
}

@Serializable
enum class HoldReason {
    NEAR_MISS, FIRST_MISS, FEWER_SETS, LIGHTER, CONSOLIDATE, NOT_THE_WEIGHT, AT_TOP,
    /** Short of the target, but every short set was stopped with the reps left in reserve: a choice, not the weight. */
    STOPPED_EARLY,
    /** The first week of a block asks for a rep more in reserve: falling short of the target then is what was asked. */
    INTRO,
    /** The days before the goal's date: fewer sets at the same weight, the progress kept for after the test. */
    TAPER,
    /** The goal's test of the max: single attempts, the progress of the plan as it was. */
    TEST,
}

data class Evaluation(val state: SlotState, val outcome: Outcome, val e1rm: Double?)

/** In-session hint after a set: change the weight for the next sets. */
data class Adjustment(val weight: Double, val reps: Int, val heavier: Boolean)

/**
 * The next set, said after every set — not only when the weight changes (silence read as "no idea"). [reserve]: the
 * reserve the last set really had (missed reps count below zero), null when unknown; [plus]: the next one is the "N+".
 */
data class NextSet(val weight: Double, val reps: Int, val change: Int, val reserve: Int?, val plannedReserve: Int, val plus: Boolean, val calibrate: Boolean)

/**
 * Progression on top of an e1RM model, with feedback from the last set.
 *
 * - First session of an exercise: find the working weight. Every set goes as far as it cleanly can with 1–2 reps in
 *   reserve, the weight is corrected between sets from the estimate, and the best estimate sets the working weight.
 * - The last set of main and secondary lifts is "N+" (autoregulation in the spirit of APRE, Mann et al. 2010): reps
 *   beyond the target show how much stronger the lifter got even when "how many more could you do" is skipped.
 * - Success: novices on compound lifts add weight after every session (linear phase; a double step when the "+" set
 *   shows 2+ spare reps); everybody else climbs the rep range, then adds weight. 4+ spare reps → straight to the
 *   weight the estimate supports (+10 % at most, novices +15 %). Nothing to spare on the "+" set → the weight stays
 *   (a rated grind is believed for two sessions, then the reps go up instead of the weight).
 * - Short: a near miss repeats the weight; a clear miss moves half way toward what was shown (all the way after two
 *   misses or when the first set was 3+ reps short), never more than −10 % at once; three stalls in a row → −10 % and
 *   back to the bottom of the range (Starting Strength reset). The linear phase ends at the first of these.
 * - Never below 85 % of what the best estimate of the last weeks supports: a bad day or two, or reps left on the table,
 *   cannot drag the weights down. The third session in a row short of the plan is no bad day: then the weight comes
 *   down whatever the weeks' best says.
 * - Back after 2+ weeks off: 5–15 % lighter.
 */
object Progression {
    private const val CALIBRATION_RIR = 2
    private const val TOP_RIR = 1
    private const val FLOOR = 0.85
    /** A first set this close to the plan's weight, its reps made, is the way up to it; lighter ones are a warm-up. */
    private const val RAMP = 0.8
    /** Reps beyond the top of the range allowed while the next weight is out of reach. */
    private const val OVERFLOW = 4
    /** Reps to failure with the body alone from which an assisted exercise gets no help: sets of three, two in reserve. */
    private const val OWN_RTF = 5.0

    /** Total load in kg that the muscles move, used for e1RM (the moved share of body weight included). */
    fun effectiveLoad(ex: Exercise, weight: Double, bodyWeight: Double): Double =
        if (ex.load == LoadKind.BODYWEIGHT_PLUS) ex.bodyShare * bodyWeight + weight else weight

    /** Weight to put on (or, for assisted exercises, negative assistance) for a total [load]. */
    fun toWeight(ex: Exercise, load: Double, bodyWeight: Double): Double {
        if (ex.load != LoadKind.BODYWEIGHT_PLUS) return load
        val extra = load - ex.bodyShare * bodyWeight
        return if (ex.assisted) max(-maxAssist(ex, bodyWeight), extra) else max(0.0, extra)
    }

    /**
     * The lightest load the plan gives. For an assisted exercise (pull-ups, dips) it is the body alone once [e1rm] says
     * five or more reps to failure with it: help (a band, the gravitron) is for those who cannot pull themselves up yet.
     * Not every gym has one, and whoever does five builds up with the body alone, a few reps at a time — a friend doing
     * his sets with the body and +5 kg was given «помощь 7.5 кг» to keep two reps in reserve. Otherwise [minWeight].
     */
    fun lightest(ex: Exercise, bodyWeight: Double, e1rm: Double?): Double =
        if (ex.assisted && e1rm != null && e1rm > 0 && OneRm.rtfAt(e1rm, effectiveLoad(ex, 0.0, bodyWeight)) >= OWN_RTF - 1e-6) 0.0
        else minWeight(ex, bodyWeight)

    /** Reps with [rir] in reserve at [weight] by [e1rm], at least one, at most [most]. */
    private fun repsAt(ex: Exercise, e1rm: Double, weight: Double, rir: Int, bodyWeight: Double, most: Int): Int =
        floor(OneRm.rtfAt(e1rm, effectiveLoad(ex, weight, bodyWeight)) - rir).toInt().coerceIn(1, max(1, most))

    /** Most assistance an assisted machine or band gives: about 70 % of the moved body weight. */
    fun maxAssist(ex: Exercise, bodyWeight: Double): Double = floorTo(ex.bodyShare * bodyWeight * 0.7, ex.step, ex.stepFrom)

    /** The person's own factor on start-weight guesses from how far off the earlier ones were ([ratios]: found / guessed). */
    fun ownStart(ratios: List<Double>): Double {
        if (ratios.size < 2) return 1.0
        val s = ratios.sorted()
        val m = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        return m.coerceIn(0.4, 2.5)
    }

    fun startHint(ex: Exercise, bodyWeight: Double, female: Boolean, trained: Double): Double? {
        if (ex.load != LoadKind.EXTERNAL) return if (ex.load == LoadKind.BODYWEIGHT_PLUS) 0.0 else null
        var w = ex.startRatio * bodyWeight * (if (female) 0.6 else 1.0) * trained
        if (ex.bar != null) w = max(ex.bar, w)
        val st = ex.stepAt(w)
        // Never past the heaviest weight the gym has for it.
        return ex.atMost(max(st, roundTo(w, st, ex.stepFrom)))
    }

    fun prescribe(
        ex: Exercise,
        spec: SlotSpec,
        state: SlotState,
        phase: Phase = Phase.NORMAL,
        rirOffset: Int = 0,
        e1rm: Double? = null,
        bodyWeight: Double = 75.0,
        hint: Double? = null,
        daysSinceLast: Long? = null,
        topRir: Int = TOP_RIR,
        novice: Boolean = false,
        ownBest: Double? = null,
    ): Prescription {
        val rir = (spec.rir + rirOffset).coerceIn(0, 5)
        if (ex.load == LoadKind.TIMED) {
            return Prescription(null, state.reps, setsFor(spec, phase), rir, calibrate = false, phase = phase)
        }
        // On the exercise's own steps: a step changed for this gym (5 kg plates only) applies to the stored weight too — and
        // so does the gym's heaviest (a stack that ends at 92: a weight from before it was set, or one the coach set).
        var weight = state.weight?.let { ex.atMost(floorTo(it, ex.stepAt(it), ex.stepFrom)) }
        var reps = state.reps
        var calibrate = false
        var afterBreak: Double? = null
        // Whether help is needed at all ([lightest]): by the estimate, or by the latest session done without help.
        val known = listOfNotNull(e1rm, ownBest).filter { it > 0 }.maxOrNull()
        val lowest = lightest(ex, bodyWeight, known)
        // The body alone cannot get lighter: where the weight was to come down below it, the reps do instead.
        fun heldAtBody(w: Double, raw: Double) = ex.assisted && known != null && w <= lowest + 1e-9 && raw < lowest - 1e-9
        if (weight == null) {
            if (e1rm != null && e1rm > 0) {
                // A new rep range of a known exercise: from the estimate, lighter after a break like any weight.
                val raw = toWeight(ex, OneRm.loadFor(e1rm, state.reps, rir) * layoffFactor(daysSinceLast), bodyWeight)
                val onGrid = floorTo(raw, ex.stepAt(raw), ex.stepFrom).coerceAtLeast(lowest)
                val capped = ex.atMost(onGrid)
                weight = capped
                // The body alone is more than the range's bottom asks for: the reps it allows, built up from there.
                if (raw < lowest - 1e-9 && known != null) reps = repsAt(ex, known * layoffFactor(daysSinceLast), lowest, rir, bodyWeight, state.reps)
                // The gym's heaviest is less than the range's bottom asks for: the reps the estimate gives there, past the bottom.
                if (capped < onGrid - 1e-9) reps = max(reps, repsAt(ex, e1rm * layoffFactor(daysSinceLast), capped, rir, bodyWeight, spec.repMax + OVERFLOW))
            } else {
                calibrate = true
            }
        } else {
            // Help left from before (an older version kept it while the sets went on with the body alone) and the latest
            // session, done without help, shows five and more with the body: the body alone, at the reps it shows. Only
            // that session's sets count — not an estimate made from sets with help (a step at a time takes the help away
            // there), nor help the person or the coach chose (then [ownBest] is null).
            if (ex.assisted && weight < 0 && ownBest != null && lightest(ex, bodyWeight, ownBest) >= 0.0) {
                reps = repsAt(ex, ownBest, 0.0, rir, bodyWeight, state.reps)
                weight = 0.0
            }
            // Back after a break: strength holds for about three weeks, then fades.
            val factor = layoffFactor(daysSinceLast)
            if (factor < 1.0) {
                val load = effectiveLoad(ex, weight, bodyWeight)
                val raw = toWeight(ex, load * factor, bodyWeight)
                weight = down(ex, weight, raw, lowest)
                // By the better of the estimate and the reps held before the break: a weight comes down with its reps kept,
                // not to what a careful estimate leaves (Егор, 22.12: 5, 5, 5 came back as 2 after seventeen days).
                if (heldAtBody(weight, raw)) reps = repsAt(ex, max(known!!, OneRm.estimate(load, reps, rir)) * factor, weight, rir, bodyWeight, reps)
                // Reps held below the range at the weight before the break: with less on, up to the range as far as the
                // estimate has them (92 × 5 of an 8–10 range came back as 84 × 5 where 84 × 8 was there).
                else if (reps < spec.repMin && e1rm != null && e1rm > 0 && weight < state.weight!! - 1e-9) {
                    reps = max(reps, repsAt(ex, e1rm * factor, weight, rir, bodyWeight, spec.repMin))
                }
                // Where a session that keeps the progress (a lighter one, the taper) goes on from ([Prescription.afterBreak]).
                afterBreak = weight
            }
        }
        val deload = phase == Phase.DELOAD
        if (deload && weight != null) {
            val raw = toWeight(ex, effectiveLoad(ex, weight, bodyWeight) * 0.9, bodyWeight)
            weight = down(ex, weight, raw, lowest)
            // Two more in reserve in the lighter week (below), so the reps the estimate gives with that reserve.
            if (heldAtBody(weight, raw)) reps = repsAt(ex, known!!, weight, rir + 2, bodyWeight, reps)
        }
        // A novice's first time on an exercise: two sets, three reps short of failure. A beginner cannot tell "two left"
        // yet, and the first time is the one that makes the muscles sore; from the next session, the plan's sets.
        val gentle = calibrate && novice && !deload
        val sets = setsFor(spec, phase).let { if (gentle) min(it, 2) else it }
        val top = !deload && !calibrate && sets >= 2 && phase != Phase.TAPER
        val plannedRir = when {
            deload -> rir + 2
            calibrate -> CALIBRATION_RIR + if (gentle) 1 else 0
            else -> rir
        }
        return Prescription(
            weight, reps, sets, plannedRir, calibrate, if (calibrate) hint else null, phase, top, intro = rirOffset > 0 && !calibrate, topRir = topRir,
            afterBreak = afterBreak,
        )
    }

    /** Lowest weight the exercise allows: the most assistance for assisted body-weight exercises, the empty bar, or 0. */
    fun minWeight(ex: Exercise, bodyWeight: Double): Double = when {
        ex.assisted -> -maxAssist(ex, bodyWeight)
        ex.load == LoadKind.EXTERNAL && ex.bar != null -> ex.bar
        // A machine, cable or dumbbell is never 0 kg: its lightest is one step (the lightest plate or dumbbell), or the
        // stack's first weight when its steps go from one (9, 14, 19 …).
        ex.load == LoadKind.EXTERNAL && ex.stepFrom > 0 -> ex.stepFrom
        ex.load == LoadKind.EXTERNAL -> ex.fineStep ?: ex.step
        else -> 0.0
    }

    /**
     * [raw] (lighter than [w]) on the exercise's steps: the step below, unless that cuts far more than meant — then the
     * nearest step, never above [w]. A coarse step keeps the weight rather than cutting it by half (10 % of a 5 kg leg
     * extension is not 5 kg); the lighter week then comes from fewer sets and more reps in reserve. Never below the
     * lightest load ([lowest]; with the body alone that is the body, not help).
     */
    private fun down(ex: Exercise, w: Double, raw: Double, lowest: Double): Double {
        val st = ex.stepAt(raw)
        val floor = floorTo(raw, st, ex.stepFrom)
        val to = if (raw - floor > 0.05 * abs(w)) min(w, roundTo(raw, st, ex.stepFrom)) else floor
        return to.coerceAtLeast(min(w, lowest))
    }

    /** 10 % lighter in total load (for body-weight exercises the body counts too). */
    private fun lighter(ex: Exercise, w: Double, bodyWeight: Double) = toWeight(ex, effectiveLoad(ex, w, bodyWeight) * 0.9, bodyWeight)

    /** Load multiplier for the first session after [days] without this exercise. */
    fun layoffFactor(days: Long?): Double = when {
        days == null || days <= 14 -> 1.0
        days <= 28 -> 0.95
        days <= 56 -> 0.90
        else -> 0.85
    }

    private fun setsFor(spec: SlotSpec, phase: Phase) =
        if (phase == Phase.DELOAD) max(1, ceil(spec.sets / 2.0).toInt()) else spec.sets

    /**
     * Reps in reserve for a set the lifter did not rate. Calibration sets and "+" sets were told to stop with 2 (3 the
     * first time for a novice) and 1 in reserve; regular sets at the target count as planned, extra reps come out of the
     * reserve; short sets are taken as done to failure.
     */
    fun assumedRir(set: DoneSet, index: Int, p: Prescription): Int = set.rir ?: when {
        p.calibrate -> p.rir
        // Past the target it stopped where told; at the target only, it may have had less left: the closer one.
        p.top && index == p.sets - 1 && set.reps >= p.reps -> if (set.reps > p.reps) p.topRir else TOP_RIR
        set.reps >= p.reps -> max(0, p.rir - (set.reps - p.reps))
        else -> 0
    }

    /**
     * Best e1RM of the session. Estimates from sets past 12 reps or 4 in reserve are unreliable (they run high): such a
     * set counts as 12 reps and at most 4 in reserve — what it surely was at least, the reps past 12 as reserve. Left
     * out instead, one rep more (13 on the "+" set) or «ещё 5+» for «ещё 4» gave a lower estimate and a lighter next
     * plan for the set done better; with the reps cut to 12 and the reserve kept as said, a rep more past the target
     * (one less in reserve, unrated) did the same. When every set is past 12 (a range of 15–20), they count as they are.
     */
    fun e1rmOf(ex: Exercise, sets: List<DoneSet>, p: Prescription, bodyWeight: Double): Double? {
        val rated = sets.mapIndexedNotNull { i, s -> if (s.reps > 0) s to assumedRir(s, i, p) else null }
        val good = if (rated.none { (s, _) -> s.reps <= 12 }) rated else rated.map { (s, rir) -> s.copy(reps = min(s.reps, 12)) to min(4, rir + max(0, s.reps - 12)) }
        return good.maxOfOrNull { (s, rir) -> OneRm.estimate(effectiveLoad(ex, s.weight, bodyWeight), s.reps, rir) }
    }

    /** Sets rated against [target] and [plannedRir] alone (no calibration, no "+" set). */
    fun e1rmOf(ex: Exercise, sets: List<DoneSet>, target: Int, plannedRir: Int, bodyWeight: Double): Double? =
        e1rmOf(ex, sets, Prescription(null, target, sets.size, plannedRir, calibrate = false), bodyWeight)

    /**
     * Working e1RM after a session. Within ±10 % of the current value it moves half way up or 30 % down;
     * outliers move it only 15 %. One session changes it by at most +5 % (+7.5 % for novices) or −7.5 %.
     */
    fun smoothE1rm(old: Double?, observed: Double, novice: Boolean = false): Double {
        if (old == null || old <= 0) return observed
        val ratio = observed / old
        val alpha = if (ratio in 0.90..1.10) (if (observed > old) 0.5 else 0.3) else 0.15
        val next = old + alpha * (observed - old)
        return next.coerceIn(old * 0.925, old * (if (novice) 1.075 else 1.05))
    }

    /** Linear phase: novices, compound lifts with external load, while one step is at most 7.5 % of the weight (simulations: bigger steps cause more misses and less gain). */
    private fun linearPhase(ex: Exercise, spec: SlotSpec, state: SlotState, novice: Boolean, w: Double, inc: Double) =
        novice && state.linear && ex.compound && ex.load == LoadKind.EXTERNAL && spec.role != SlotRole.ACCESSORY &&
            w > 0 && inc / w <= 0.075

    /**
     * Next target from a finished session.
     * [novice] enables the linear phase and bigger jumps; [recentBest] is the best e1RM of the last weeks (the floor).
     */
    fun evaluate(
        ex: Exercise,
        spec: SlotSpec,
        state: SlotState,
        p: Prescription,
        done: List<DoneSet>,
        bodyWeight: Double = 75.0,
        novice: Boolean = false,
        recentBest: Double? = null,
    ): Evaluation {
        val work = done.filter { it.reps > 0 }
        if (work.isEmpty()) return Evaluation(state, Outcome.NotDone, null)
        val sessions = state.sessions + 1
        if (ex.load == LoadKind.TIMED) {
            if (p.phase == Phase.DELOAD) return Evaluation(state.copy(sessions = sessions), Outcome.Deload, null)
            return evaluateTimed(spec, state, p, work)
        }

        val e1rm = e1rmOf(ex, done, p, bodyWeight)!!
        // The lighter week keeps the progress — but a first time that falls in it (a new exercise) still found the
        // weight: its sets were the search, not thrown away to search again next time.
        val firstTime = p.calibrate || state.weight == null || p.weight == null
        // Back after a break, the progress kept is the weight the break made lighter ([Prescription.afterBreak]): this
        // session is the last time done, so the next one no longer counts the break.
        fun SlotState.keptAfterBreak() = p.afterBreak?.takeIf { weight != null && it < weight - 1e-9 }?.let { copy(weight = it) } ?: this
        if (p.phase == Phase.DELOAD && !firstTime) return Evaluation(state.copy(sessions = sessions).keptAfterBreak(), Outcome.Deload, e1rm)
        // The lightest load to go to: for pull-ups and dips the body alone once this or recent sets show five and more.
        val lowest = lightest(ex, bodyWeight, listOfNotNull(e1rm, recentBest).maxOrNull())
        // The taper and the test serve the goal's day: the weight and the reps to aim for stay as they were.
        // A first time on the goal's days (no weight kept yet, the plan from the estimate) is read like any first time:
        // held instead, the sets done left no weight behind.
        if (p.phase == Phase.TEST && !firstTime || p.phase == Phase.TAPER && !firstTime) {
            val reason = if (p.phase == Phase.TAPER) HoldReason.TAPER else HoldReason.TEST
            val kept = state.copy(sessions = sessions).keptAfterBreak()
            return Evaluation(kept, Outcome.Hold(kept.weight ?: p.weight ?: 0.0, kept.reps, reason), e1rm)
        }

        fun supported(e: Double, reps: Int, rir: Int) = toWeight(ex, OneRm.loadFor(e, reps, rir), bodyWeight)

        if (firstTime) {
            // Sets of very different reps were mixed while searching: trust the heaviest one (fewest reps to
            // failure, least extrapolation), not the most optimistic estimate.
            val rated = done.mapIndexedNotNull { i, s -> if (s.reps > 0) s to assumedRir(s, i, p) else null }
            // A second set at a weight already done is a tired repeat: the first set at that weight speaks for it.
            val fresh = rated.filterIndexed { i, (s, _) -> rated.take(i).none { abs(it.first.weight - s.weight) < 1e-9 } }
            val best = fresh.minWith(compareBy<Pair<DoneSet, Int>> { (s, rir) -> s.reps + rir }.thenByDescending { it.first.weight })
            val estimate = OneRm.estimate(effectiveLoad(ex, best.first.weight, bodyWeight), best.first.reps, best.second)
            val raw = supported(estimate, spec.repMin, spec.rir)
            // Help only for whoever the trusted set says needs it (five and more with the body alone need none).
            val low = lightest(ex, bodyWeight, listOfNotNull(estimate, recentBest).maxOrNull())
            val onGrid = max(low, floorTo(raw, ex.stepAt(raw), ex.stepFrom))
            // No heavier than the gym's heaviest (a stack that ends at 92).
            val w = ex.atMost(onGrid)
            // The range's bottom asks for more than the lightest load allows (an empty bar too heavy for 8, five
            // pull-ups with the body alone): the reps there with the planned reserve, built up from there — not a
            // target missed session after session. Less than the heaviest there is: the reps the estimate gives there.
            val reps = when {
                raw < low - 1e-9 -> repsAt(ex, estimate, w, spec.rir, bodyWeight, spec.repMin)
                w < onGrid - 1e-9 -> max(spec.repMin, repsAt(ex, estimate, w, spec.rir, bodyWeight, spec.repMax + OVERFLOW))
                else -> spec.repMin
            }
            // A plan given (a new rep range of a known exercise, from the estimate) and made in every set at its weight or
            // heavier: what was done is kept — that weight, those reps at least (more where the estimate has them there).
            // Read afresh, rows 50 × 6 with three left and 52.5 × 6 to failure went to 47.5 × 6 (the most careful set,
            // rounded down), kickbacks 3 × 10 twice to 2 × 12, dips with the body × 2 to × 1.
            // Done heavier, the lowest weight every set reached is what was done, as after any session.
            // Not the test's single attempts, though: they are no sets of the range. Taken as made, the opener × 1 became
            // the plan of the heavy days (95 × 1, four sets «оставь 2» — 93 % of the max each), where the trusted set
            // (the heaviest single) gives the range's weight as for any first time.
            val given = p.weight
            val sets = done.filter { it.reps > 0 }.take(p.sets)
            val made = given != null && !p.calibrate && p.phase != Phase.TEST && sets.size >= p.sets &&
                sets.all { it.weight >= given - ex.stepAt(given) / 2 && it.reps >= p.reps }
            val reached = if (made) max(given!!, floorTo(sets.minOf { it.weight }, ex.stepAt(given), ex.stepFrom)) else 0.0
            if (made && (w < reached - 1e-9 || abs(w - reached) < 1e-9 && reps < p.reps)) {
                val r = max(p.reps, repsAt(ex, estimate, reached, spec.rir, bodyWeight, max(spec.repMax, p.reps)))
                return Evaluation(SlotState(reached, r, 0, 0, sessions, state.linear), Outcome.Calibrated(reached, r), estimate)
            }
            return Evaluation(SlotState(w, reps, 0, 0, sessions, state.linear), Outcome.Calibrated(w, reps), estimate)
        }

        val target = p.reps
        // The planned sets in the order done (the index tells which one was the "+" set). Sets done lighter than
        // planned — usually after the app's own hint — count as small misses at the planned weight; within half a step
        // below it is the plan's weight (a 65 kg plan on a stack that goes 64, 68). Every set at the plan or above it:
        // the lowest weight they all reached is what was done, and what the reps are read against.
        val planned = done.filter { it.reps > 0 }.take(p.sets)
        val tol = ex.stepAt(p.weight) / 2
        // The way up to the weight: a first set a little lighter with its reps made, and every set after it at the plan or
        // above it. No miss of the plan's weight — it was reached (Denis, 18.12: 60 × 11 «ещё 4», 84 × 5, 76 × 8 «ещё 3»
        // on 68 × 8 was «недобор», and 68 × 8 again).
        val ramp = if (planned.size > 1 && planned[0].weight < p.weight - tol && planned[0].reps >= p.reps &&
            effectiveLoad(ex, planned[0].weight, bodyWeight) >= effectiveLoad(ex, p.weight, bodyWeight) * RAMP &&
            planned.drop(1).all { it.weight >= p.weight - tol }
        ) 1 else 0
        val lighter = planned.count { it.weight < p.weight - tol } - ramp
        // Not the weight most of the sets reached: tried on Denis's 85, 90, 90 and dropped — in the simulated lifters,
        // whoever over-rates the reserve then missed 15–20 % of the sets (the in-session hint takes him to 90 anyway).
        val w = if (lighter == 0 && planned.isNotEmpty()) max(p.weight, floorTo(planned.drop(ramp).minOf { it.weight }, ex.stepAt(p.weight), ex.stepFrom)) else p.weight
        // The weight of this session is where progress goes on from: heavier sets credited, and a weight the plan made
        // lighter (back after a break) kept — a session held there (fewer sets, stopped early) did not jump back to the
        // weight before the break next time (+15–22 % after a shaky first session back).
        // The same for the reps: the session's target, where the plan set its own (with the body alone instead of help,
        // after a break) — a session held at «свой вес × 7» kept the 11 stored with the help, and asked 11 next time.
        @Suppress("NAME_SHADOWING") val state = if (abs(w - (state.weight ?: w)) > 1e-9 || state.reps != p.reps) state.copy(weight = w, reps = p.reps) else state
        val step = ex.stepAt(w)
        val inc = spec.increment ?: step
        // 85 % of the total load (for assisted exercises that means more help, not 85 % of it). It holds a bad day or
        // two, not a third session in a row short of the plan: held up by the weeks' best for as long as it stood, a
        // lifter a fifth weaker did 12, 11, 10, 10 to failure on 25 × 15 and was told «repeat 25 × 15» every time.
        val floor = recentBest?.takeIf { state.stalls < 2 && state.misses < 2 }
            ?.let { floorTo(toWeight(ex, OneRm.loadFor(it, target, p.rir) * FLOOR, bodyWeight), step, ex.stepFrom) }
        fun floored(x: Double) = if (floor != null) max(x, min(floor, w)) else x

        if (lighter > 0 && lighter == planned.size) {
            // Every set lighter than the plan: once, the plan stays (another day, plates missing). Again, with the sets
            // saying the plan is out of reach, it comes to what they support, −10 % at most: the plan stood at 70 for
            // whoever did 65 × 9 to failure every time, and never met him.
            val shown = floorTo(supported(e1rm, target, p.rir), step, ex.stepFrom)
            if (shown < w - 1e-9 && state.misses >= 1) {
                val to = floored(max(lowest, max(shown, floorTo(lighter(ex, w, bodyWeight), step, ex.stepFrom))))
                if (to < w - 1e-9) {
                    // And the reps they support there (with the plan's reserve), no more than the target.
                    val r = max(1, min(target, kotlin.math.floor(OneRm.rtfAt(e1rm, effectiveLoad(ex, to, bodyWeight)) - p.rir + 1e-9).toInt()))
                    return Evaluation(SlotState(to, r, 0, 0, sessions, false, cutFrom = w, cutReps = planned.first().reps), Outcome.Reduce(w, to, r), e1rm)
                }
                // The weight cannot come down (no help for whoever does five alone, the floor of the weeks' best): the reps
                // do, to what the sets support at it — dips with 15 kg of help instead of 7.5, again and again, kept 7.5 × 17
                // where 14.7 were there to failure.
                val r = max(1, min(target, kotlin.math.floor(OneRm.rtfAt(e1rm, effectiveLoad(ex, w, bodyWeight)) - p.rir + 1e-9).toInt()))
                // Below the range, though, it is the weight that comes down, whatever the weeks' best says: lighter twice in
                // a row is the weight he picks himself (92 × 7 planned, 85 × 8 and 80 × 9 done — the plan said 92 × 5 where
                // the range is 8–10).
                if (r < spec.repMin) {
                    val fits = floorTo(supported(e1rm, spec.repMin, p.rir), step, ex.stepFrom)
                    val down = max(lowest, max(fits, floorTo(lighter(ex, w, bodyWeight), step, ex.stepFrom)))
                    if (down < w - 1e-9) {
                        val there = max(1, min(spec.repMin, kotlin.math.floor(OneRm.rtfAt(e1rm, effectiveLoad(ex, down, bodyWeight)) - p.rir + 1e-9).toInt()))
                        if (there > r) return Evaluation(SlotState(down, there, 0, 0, sessions, false, cutFrom = w, cutReps = planned.first().reps), Outcome.Reduce(w, down, there), e1rm)
                    }
                }
                if (r < target) {
                    return Evaluation(SlotState(w, r, 0, 0, sessions, false, cutFrom = state.cutFrom, cutReps = state.cutReps), Outcome.LowerReps(w, target, r), e1rm)
                }
            }
            return Evaluation(state.copy(sessions = sessions, misses = if (shown < w - 1e-9) state.misses + 1 else state.misses), Outcome.Hold(w, target, HoldReason.LIGHTER), e1rm)
        }
        val regularCount = if (p.top) p.sets - 1 else p.sets
        val regular = planned.take(regularCount)
        val top = if (p.top) planned.getOrNull(regularCount) else null
        // The reps of each set as they would be at [w] with the same reserve: a set done heavier (after a hint) and short
        // of the target is no miss of [w] — 35 × 7 to failure is about 30 × 11. Counted as a miss, the hints' own climb
        // (30 × 8 with four to spare → 32.5 → 35 × 7) held and reset a lifter at 30 again and again: he never moved on.
        // The best over the reserves up to the one said: the chart's steps are uneven, and a rep more in reserve came out
        // as a rep less at [w] (62.5 × 5 «ещё 2» read 52.5 × 9 where «ещё 1» read × 10, and the plan was cut to 45).
        // To the nearest rep: the estimate is no finer, and 147.5 × 14 read as 142.5 × 14.95 was a miss (held) where the
        // same sets a step lighter jumped by 20 kg. The reps themselves are kept for the reach of the range's bottom.
        val atWeight = planned.mapIndexed { i, s ->
            if (s.weight <= w + tol) null else {
                val load = effectiveLoad(ex, s.weight, bodyWeight)
                (0..assumedRir(s, i, p)).maxOf { r -> OneRm.rtfAt(OneRm.estimate(load, s.reps, r), effectiveLoad(ex, w, bodyWeight)) - r }
            }
        }
        val equiv = planned.mapIndexed { i, s -> atWeight[i]?.let { max(s.reps, kotlin.math.floor(it + 0.5 + 1e-9).toInt()) } ?: s.reps }
        val allAtTarget = lighter == 0 && equiv.all { it >= target }
        if (allAtTarget && planned.size < p.sets) {
            return Evaluation(state.copy(sessions = sessions), Outcome.Hold(w, target, HoldReason.FEWER_SETS), e1rm)
        }
        val hitAll = allAtTarget
        // Reached on the way up and heavier than planned: that weight is the progress, its reps are the next target.
        if (hitAll && ramp > 0 && w > p.weight + tol) {
            return Evaluation(SlotState(w, target, 0, 0, sessions, state.linear), Outcome.AddWeight(p.weight, w, target), e1rm)
        }
        // The block's first week asked for more in reserve: a rep or two short of the target is following it, not a miss —
        // the weight and the target stay (before, this lowered the reps or the weight of whoever did as told). Further
        // short than that is a miss as in any week.
        val introNear = max(target - 2, kotlin.math.ceil(target * 0.75).toInt())
        // Sets lighter than the plan that week are the app's own hint keeping the reserve asked (a first set rated as in any
        // week, «ещё 1» with three asked, takes the next ones lighter, a tenth at most): made to the target, they follow
        // the plan too. Counted as small misses, whoever did as told was held with a stall — with one carried through the
        // lighter week, a rep of the target came off — where the same sets at the plan's weight added a rep.
        val hinted = planned.filter { it.weight < p.weight - tol }.all { s ->
            effectiveLoad(ex, s.weight, bodyWeight) >= effectiveLoad(ex, p.weight, bodyWeight) * 0.9 - tol && s.reps >= target
        }
        if (p.intro && !hitAll && hinted && planned.size >= p.sets && equiv.all { it >= introNear }) {
            return Evaluation(state.copy(sessions = sessions), Outcome.Hold(w, target, HoldReason.INTRO), e1rm)
        }

        if (hitAll) {
            // Spare reps: on the "+" set, reps beyond the target with one kept in reserve; otherwise the reported
            // reserve beyond the plan; unknown when neither is there.
            val spare: Int? = when {
                // Counted against one in reserve whatever the set was told: stopping earlier does not slow the weights.
                top != null -> {
                    val topRir = top.rir ?: if (top.reps > target) p.topRir else TOP_RIR
                    // Done at another weight than [w] (heavier, after a hint): its reps as they would be at [w].
                    val reps = if (abs(top.weight - w) < 1e-9) top.reps.toDouble()
                    else OneRm.rtfAt(OneRm.estimate(effectiveLoad(ex, top.weight, bodyWeight), top.reps, topRir), effectiveLoad(ex, w, bodyWeight)) - topRir
                    kotlin.math.floor(reps - target + (topRir - TOP_RIR)).toInt()
                }
                regular.all { it.rir != null } -> regular.minOf { it.rir!! - p.rir + (it.reps - target) }
                else -> null
            }
            // ...unless the "+" set, the set nearest failure, was rated with nothing to spare: ratings far from failure run high.
            val reportedEasy = regular.isNotEmpty() && regular.all { (it.rir ?: -1) >= p.rir + 2 } && !(top?.rir != null && spare != null && spare <= 0)
            val linear = linearPhase(ex, spec, state, novice, w, inc)
            // One step of this exercise is a big share of the weight (light dumbbells): progress through reps first.
            val coarse = w > 0 && step / w > 0.10
            // On such a step back to a weight already cut from, the reps done decide, a reserve said counting one at most:
            // a rating too generous (10 × 10 «ещё 3» with one or two there) read the dumbbell fallen short at, a fifth
            // heavier, as 12 × 7 — the lifter went up, fell short, came back and went up again, month after month. The
            // reps are facts, the reserve a guess. The first time up the reserve said is believed (an honest «ещё 3» held
            // back stayed a dumbbell lighter than it could for weeks). The cut is remembered while the reps climb back
            // below it: forgotten at the first rep added, the way back was a first time up again.
            val back = coarse && state.cutFrom != null && w + inc >= state.cutFrom - tol
            // The cut kept on a state at [at] while [at] is still below the weight cut from (a dumbbell up on the way back,
            // 8 → 9 after 10 fell short).
            fun SlotState.keepingCut(at: Double) =
                if (coarse && state.cutFrom != null && at < state.cutFrom - tol) copy(cutFrom = state.cutFrom, cutReps = state.cutReps) else this
            val sure = if (!back) e1rm else min(e1rm, e1rmOf(ex, planned.mapIndexed { i, d -> d.copy(rir = min(assumedRir(d, i, p), TOP_RIR)) }, p, bodyWeight) ?: e1rm)
            // Below the range at the lightest load (see the short branch below): reps, not weight, come first.
            val belowAtMin = target < spec.repMin && w <= lowest + 1e-9
            if ((spare != null && spare >= 4 || reportedEasy) && !belowAtMin) {
                if (coarse) {
                    // A big step to the next weight: take it if the estimate says enough reps are there,
                    // otherwise a few more reps with this weight.
                    val expectedNext = OneRm.rtfAt(sure, effectiveLoad(ex, w + inc, bodyWeight)) - p.rir
                    // Not past the gym's heaviest: there the reps grow instead.
                    if (expectedNext >= spec.repMin - 1 && ex.fits(w + inc)) {
                        // Three reps over the target at most, as more reps go: one heavy set after a hint (8 × 4 among
                        // 5 × 4) took 5 × 4 to 6 × 10, where the same sets a step heavier went to 6 × 6.
                        val r = min(target + 3, expectedNext.toInt().coerceIn(max(1, spec.repMin - 1), max(spec.repMin, spec.repMax - 1)))
                        return Evaluation(SlotState(w + inc, r, 0, 0, sessions, state.linear).keepingCut(w + inc), Outcome.AddWeight(w, w + inc, r), e1rm)
                    }
                    val r = min(spec.repMax + OVERFLOW, target + min(3, max(2, (spare ?: 3) - 1)))
                    if (r > target) return Evaluation(SlotState(w, r, 0, 0, sessions, state.linear).keepingCut(w), Outcome.AddReps(w, target, r), e1rm)
                    // The reps are at their most here and the next weight is out of the range's reach: the next weight at
                    // the reps the estimate gives there, built up from below the range — not these reps at it (5 × 23 went
                    // to 7.5 × 23, a set of 26 to failure where the estimate saw 16). None past the heaviest (held, below).
                    if (ex.fits(w + inc)) {
                        val below = max(1, expectedNext.toInt())
                        return Evaluation(SlotState(w + inc, below, 0, 0, sessions, state.linear).keepingCut(w + inc), Outcome.AddWeight(w, w + inc, below), e1rm)
                    }
                }
                // A tenth of the load moved (15 % for a novice): of the help itself (−20 × 1.1 is more help) the help came
                // off a step a session, four sessions to where the first one had shown the lifter.
                val cap = floorTo(toWeight(ex, effectiveLoad(ex, w, bodyWeight) * (if (novice) 1.15 else 1.10), bodyWeight), step, ex.stepFrom)
                val held = floorTo(supported(e1rm, target, p.rir), step, ex.stepFrom)
                // No further than the gym's heaviest; already at it, no jump (the reps grow, below).
                val to = ex.atMost(max(w + step, min(held, cap)))
                // Not even a step is there at these reps (+2.5 kg on knee raises, 7 asked where 4.8 were): no jump — the
                // reps first, or at the top the next weight at the reps the estimate gives there (below).
                if (held >= w + step - 1e-9 && to >= w + step - 1e-9 && (to > w + inc + 1e-9 || !linear)) {
                    return Evaluation(SlotState(to, target, 0, 0, sessions, state.linear), Outcome.Jump(w, to, target), e1rm)
                }
            }
            // Nothing to spare (or a grind): keep the weight while the body catches up. An unrated "+" set may simply
            // not have been pushed, so after one such hold the weight goes up anyway; a rated one is believed for two
            // sessions, then progress continues through reps — the gentler step.
            val rated = if (top != null) top.rir != null else regular.all { it.rir != null }
            val stuck = spare != null && spare <= 0
            // More reps than asked in every set are done already, whatever was left at the end: 8, 8 and 7 to failure on
            // 75 × 6 was «снова 75 × 6» — less than each of his sets.
            val least = planned.drop(ramp).minOf { it.reps }
            if (stuck && least > target && target < spec.repMax) {
                val r = min(spec.repMax, least)
                return Evaluation(SlotState(w, r, 0, 0, sessions, state.linear).keepingCut(w), Outcome.AddReps(w, target, r), e1rm)
            }
            if (stuck && state.steady < (if (rated) 2 else 1)) {
                return Evaluation(state.copy(stalls = 0, misses = 0, sessions = sessions, steady = state.steady + 1),
                    Outcome.Hold(w, target, HoldReason.CONSOLIDATE), e1rm)
            }
            val plenty = spare != null && spare >= 2
            if (belowAtMin) {
                val r = min(spec.repMax, target + when {
                    spare != null && spare >= 4 -> 3
                    plenty -> 2
                    else -> 1
                })
                return Evaluation(SlotState(w, r, 0, 0, sessions, state.linear), Outcome.AddReps(w, target, r), e1rm)
            }
            if (linear && !(stuck && rated)) {
                // Two steps only where the estimate has the reps there (50 × 8 with 2 left went to 55 × 8, 6.9 to failure).
                val two = plenty && OneRm.rtfAt(e1rm, effectiveLoad(ex, w + 2 * inc, bodyWeight)) >= target
                // Up to the gym's heaviest at most; already at it, the reps grow instead (below).
                val to = ex.atMost(min(w + inc * (if (two) 2 else 1), max(w + inc, floorTo(w * 1.10, step, ex.stepFrom))))
                if (to > w + 1e-9) return Evaluation(SlotState(to, target, 0, 0, sessions, true), Outcome.AddWeight(w, to, target), e1rm)
            }
            if (target < spec.repMax) {
                val r = min(spec.repMax, target + if (plenty) 2 else 1)
                return Evaluation(SlotState(w, r, 0, 0, sessions, state.linear).keepingCut(w), Outcome.AddReps(w, target, r), e1rm)
            }
            // Top of the range: more weight, and as many reps as the estimate says are there at the new weight
            // (below the range for a coarse step: build back up from there).
            val to = w + inc
            if (!ex.fits(to)) {
                // The gym has nothing heavier (Denis's lat pulldown ends at 92: the plan gave 96, the coach took it back by
                // hand): the reps grow past the range's top instead, a few at most; there the plan holds, and the way on is
                // a harder exercise (as the outcome says).
                if (target < spec.repMax + OVERFLOW) {
                    return Evaluation(SlotState(w, target + 1, 0, 0, sessions, state.linear).keepingCut(w), Outcome.AddReps(w, target, target + 1), e1rm)
                }
                return Evaluation(state.copy(stalls = 0, misses = 0, sessions = sessions), Outcome.Hold(w, target, HoldReason.AT_TOP), e1rm)
            }
            val expected = OneRm.rtfAt(sure, effectiveLoad(ex, to, bodyWeight)) - p.rir
            if (expected < spec.repMin - 1 && target < spec.repMax + OVERFLOW) {
                // The next weight is still out of reach (a big step): more reps with this one first.
                return Evaluation(SlotState(w, target + 1, 0, 0, sessions, state.linear).keepingCut(w), Outcome.AddReps(w, target, target + 1), e1rm)
            }
            // Not pulled up to the range's bottom: the reps at their most here, the next weight is taken at the reps the
            // estimate gives there, from below the range (2.5 × 19 went to 5 × 9 where one rep was there).
            val r = expected.toInt().coerceIn(1, max(spec.repMin, spec.repMax - 1))
            return Evaluation(SlotState(to, r, 0, 0, sessions, state.linear).keepingCut(to), Outcome.AddWeight(w, to, r), e1rm)
        }

        // Short of the target — but the sets at the weight that fell short were stopped with the missing reps still in
        // reserve (8 done, "2 more" said, 9 planned with 1 left): the lifter stopped, the weight did not stop them. Seen
        // in half-year simulations: such a lifter's weights sank to 60–80 % of what they could lift. The weight and the
        // target stay. Who says the weight did not stop them: a short set with the missing reps in reserve, a set at the
        // target with more reserve than planned; a set at the target with the reserve as planned, or not rated, says
        // nothing (two such outvoted a «+» set to failure one short, held as a stop by choice session after session and
        // never stalled). Each set as the engine reads it: short and not rated was to failure. Most of those with a say
        // is enough: a reported reserve is a guess, off by one now and then — and a «+» set that made the target with
        // reserve keeps its say (12 «ещё 3» after 9 «ещё 5» lowered the target where 11 «ещё 3» held it).
        val said = planned.indices.filter { planned[it].weight >= w - tol }.mapNotNull { i ->
            val r = assumedRir(planned[i], i, p)
            if (equiv[i] < target) equiv[i] + r >= target + p.rir else if (r > p.rir) true else null
        }
        // The «+» set, the one nearest failure, has the last word: short of the target with nothing to spare, the weight
        // stopped them whatever the earlier sets had in reserve (3 «ещё 2», 3 «ещё 1», 3, then 2 to failure on 45 × 3).
        val plusFailed = top != null && top.weight >= w - tol && equiv[regularCount] < target && assumedRir(top, regularCount, p) == 0
        if (!plusFailed && said.isNotEmpty() && said.count { it } * 2 > said.size) {
            return Evaluation(state.copy(sessions = sessions), Outcome.Hold(w, target, HoldReason.STOPPED_EARLY), e1rm)
        }
        val first = planned.indexOfFirst { it.weight >= w - tol }.let { if (it < 0) 0 else equiv[it] }
        val deficit = planned.indices.sumOf { i -> if (planned[i].weight < w - tol) 1 else max(0, target - equiv[i]) }
        // Done heavier than the plan is progress, whatever the reps: no stall to count toward a reset (12.5, 12.5, 15 × 8,
        // 8, 7 with 10 × 8 planned reset to 2.5 on the fourth "stall", where the same sets at 10, 10, 12.5 added a rep).
        val stalls = if (w > p.weight + 1e-9) 1 else state.stalls + 1
        val near = first >= target - 1 && deficit <= max(1, p.sets - 1)
        val cutFrom = state.cutFrom
        val doneMin = planned.indices.filter { planned[it].weight >= w - tol }.minOfOrNull { equiv[it] } ?: spec.repMin
        // In reach of the range's bottom: a heavier set's reps at the weight read whole, not rounded up (10.9 at 60 is
        // not a rep short of 12 — rounded to 11, the plan asked 60 × 12 where the estimate gave 10.9 to failure).
        val reach = planned.indices.filter { planned[it].weight >= w - tol }
            .minOfOrNull { i -> atWeight[i]?.let { max(planned[i].reps, kotlin.math.floor(it + 1e-9).toInt()) } ?: planned[i].reps } ?: spec.repMin
        if (cutFrom != null && w < cutFrom - 1e-9 && doneMin <= (state.cutReps ?: 0) && state.stalls < 2) {
            // The weight already came down and the reps did not come up — in any set: the weight is not what limits.
            // Keep it and meet the lifter at the reps they do — the weakest set's, as a rep target lowered anywhere —
            // progress starts again from there. Judged on the first set alone, a rep more in it (7 then 2, cut at 6)
            // lowered the target to 2 where 6 then 2 kept it at 6; met at the first set's reps, a rep more in the second
            // (9 then 5, cut at 4) lowered it to 5 where 9 then 4 kept 9.
            // Said twice at most, the cut still remembered. A first set that made the target is a stall counted: the
            // lifter can do it fresh and the tail falls — a lifter getting weaker was told this on 4, 4, 4, 3, then on
            // 4, 4, 3, 2, then on 4, 3, 2, 1, the stalls wiped each time, the weight held for ever; and two near misses
            // had earned a reset where it was said instead, three sessions late. A first set short of the target is a
            // new start: whoever stops a rep short of whatever is asked, and says nothing, is held, not cut every time.
            val r = max(1, min(target, doneMin))
            return Evaluation(state.copy(reps = r, stalls = if (first >= target) stalls else 0, misses = 0, sessions = sessions, linear = false, steady = 0),
                Outcome.Hold(w, r, HoldReason.NOT_THE_WEIGHT), e1rm)
        }
        // Room in the rep range: bring the rep target down to what was done before touching the weight (double
        // progression: the weight goes down only when even the bottom of the range is out of reach — a rep short of it
        // is in reach, two are not: 13 done kept the weight with 15 asked, the range's bottom).
        if (target > spec.repMin && !(near && stalls < 2) && reach >= spec.repMin - 1) {
            // Down to what the weakest set did (to the first set's reps instead, the simulated lifter who over-rates his
            // reserve missed 15 % of his targets, not 8 %).
            val r = max(spec.repMin, min(target - 1, doneMin))
            return Evaluation(SlotState(w, r, 0, 0, sessions, false, cutFrom = state.cutFrom, cutReps = state.cutReps), Outcome.LowerReps(w, target, r), e1rm)
        }
        if (w <= lowest + 1e-9 && !(near && stalls < 2)) {
            // Already at the lightest load (own body weight, the most help, the empty bar): the weight cannot come
            // down, so the rep target goes below the range to what was done and climbs from there.
            val doneAtW = planned.indices.filter { planned[it].weight >= w - tol }.map { equiv[it] }
            val r = max(1, min(target - 1, doneAtW.minOrNull() ?: 1))
            if (r < target) {
                return Evaluation(SlotState(w, r, 0, 0, sessions, false, cutFrom = state.cutFrom, cutReps = state.cutReps),
                    Outcome.LowerReps(w, target, r), e1rm)
            }
        }
        // The third session in a row without progress: −10 % and the range's bottom (Starting Strength's reset) — after a
        // clear miss as after a near one: a clear miss had cut less than a near one (−2.5 kg for 72.5 × 3, −7.5 for × 4).
        if (stalls >= 3) {
            val to = floored(max(lowest, floorTo(lighter(ex, w, bodyWeight), step, ex.stepFrom)))
            // Below a weight already cut from (or back at it), with the reps come up since (more than at the cut): the cut is
            // working, no second one — a rep more in reserve had taken 185 × 7 to 165 × 5, where the session a rep worse
            // held 185; the same sets a step heavier, back at the weight cut from, reset 45 to 35 where 42.5 was held.
            // One more session, not for good: a fourth stall at the weight is no cut working (a cut from 30 kept 25 × 15
            // for whoever did 14 to failure session after session — the cut stays remembered until a session succeeds).
            val working = cutFrom != null && w <= cutFrom + 1e-9 && first > (state.cutReps ?: 0) && stalls == 3
            if (to < w - 1e-9 && !working) {
                // The range's bottom — no more than the target was (below the range, 75 × 9 went to 65 × 12) nor than the
                // estimate (this session's or the weeks' best) gives there to failure.
                val est = max(e1rm, recentBest ?: 0.0)
                val r = max(1, min(min(spec.repMin, target), kotlin.math.floor(OneRm.rtfAt(est, effectiveLoad(ex, to, bodyWeight)) + 1e-9).toInt()))
                return Evaluation(SlotState(to, r, 0, 0, sessions, false, cutFrom = w, cutReps = first), Outcome.Reset(w, to, r), e1rm)
            }
            // Already the lightest load: it cannot step back, the target stays.
            if (near) return Evaluation(SlotState(w, target, stalls, 0, sessions, state.linear, cutFrom = state.cutFrom, cutReps = state.cutReps),
                Outcome.Hold(w, target, HoldReason.NEAR_MISS), e1rm)
        }
        if (near) {
            return Evaluation(SlotState(w, target, stalls, 0, sessions, state.linear, cutFrom = state.cutFrom, cutReps = state.cutReps),
                Outcome.Hold(w, target, HoldReason.NEAR_MISS), e1rm)
        }
        val misses = state.misses + 1
        val shown = floorTo(supported(e1rm, target, p.rir), step, ex.stepFrom)
        val big = first <= target - 3
        // Half way toward what was shown on a first miss, all the way after two or when far short; −10 % at most.
        val goal = if (big || misses >= 2) shown else floorTo(w - (w - shown) / 2, step, ex.stepFrom)
        val to = floored(max(lowest, min(w - step, max(goal, floorTo(lighter(ex, w, bodyWeight), step, ex.stepFrom)))))
        if (to >= w - 1e-9) {
            // The weight cannot come down (the floor of the weeks' best): the reps do, to what the weakest set did, the
            // range's bottom at the least. Held instead, the session one rep better — in reach of the range's bottom —
            // lowered the reps where this one kept the target it missed by far.
            if (target > spec.repMin) {
                val r = max(spec.repMin, min(target - 1, doneMin))
                return Evaluation(SlotState(w, r, 0, 0, sessions, false, cutFrom = state.cutFrom, cutReps = state.cutReps), Outcome.LowerReps(w, target, r), e1rm)
            }
            return Evaluation(SlotState(w, target, stalls, misses, sessions, false, cutFrom = state.cutFrom, cutReps = state.cutReps),
                Outcome.Hold(w, target, HoldReason.FIRST_MISS), e1rm)
        }
        // The target, unless the estimate (this session's or the weeks' best) gives fewer there even to failure: 42.5 × 6 of
        // 11 went to 32.5 × 11 where 9.5 were there.
        val r = max(1, min(target, kotlin.math.floor(OneRm.rtfAt(max(e1rm, recentBest ?: 0.0), effectiveLoad(ex, to, bodyWeight)) + 1e-9).toInt()))
        return Evaluation(SlotState(to, r, 0, 0, sessions, false, cutFrom = w, cutReps = first), Outcome.Reduce(w, to, r), e1rm)
    }

    /**
     * Holds (plank): every set held → +5 s (more if the holds were longer), up to the top of the range, where the
     * target stays. Short twice in a row → the target comes down to what the weakest set held (5 s steps, 10 s at least).
     */
    private fun evaluateTimed(spec: SlotSpec, state: SlotState, p: Prescription, work: List<DoneSet>): Evaluation {
        val secs = work.take(p.sets).map { it.reps }
        val minS = secs.min()
        val sessions = state.sessions + 1
        // Every set held, fewer of them than planned: the target stays, as for a lift (one of two side planks held for
        // 27 s of 25 was read as a miss, and the second time the target came down to 20 s).
        if (secs.size < p.sets && minS >= p.reps) {
            return Evaluation(state.copy(sessions = sessions), Outcome.Hold(0.0, p.reps, HoldReason.FEWER_SETS), null)
        }
        if (secs.size >= p.sets && minS >= p.reps) {
            if (p.reps >= spec.repMax) {
                return Evaluation(state.copy(stalls = 0, misses = 0, sessions = sessions), Outcome.Hold(0.0, p.reps, HoldReason.AT_TOP), null)
            }
            val to = min(spec.repMax, max(p.reps + 5, minS / 5 * 5 + 5))
            return Evaluation(state.copy(reps = to, stalls = 0, misses = 0, sessions = sessions), Outcome.AddReps(0.0, p.reps, to), null)
        }
        val misses = state.misses + 1
        if (misses >= 2) {
            val to = max(10, min(p.reps - 5, minS / 5 * 5))
            if (to < p.reps) {
                return Evaluation(state.copy(reps = to, stalls = 0, misses = 0, sessions = sessions), Outcome.LowerReps(0.0, p.reps, to), null)
            }
        }
        return Evaluation(state.copy(stalls = state.stalls + 1, misses = misses, sessions = sessions), Outcome.Hold(0.0, p.reps, HoldReason.NEAR_MISS), null)
    }

    /**
     * After a set: should the next sets use another weight?
     *
     * While calibrating, always: the next weight comes from what the set showed (at most +30 % per step). Otherwise it
     * follows Helms et al. (2018) — each rep of difference from the plan is worth about 4 % — by reading the set as an
     * estimate and suggesting the weight it supports for the target, kept within ±10 % of the planned weight so hints
     * never compound. It speaks up only when the set was off by 2+ reps.
     */
    /**
     * What to do in the next set of this exercise after [done] (its sets so far): the hint's weight when there is one,
     * else the same weight for the planned reps. Null when the planned sets are done.
     */
    fun nextSet(ex: Exercise, p: Prescription, done: List<DoneSet>, bodyWeight: Double = 75.0): NextSet? {
        val last = done.lastOrNull { it.reps > 0 } ?: return null
        if (done.size >= p.sets) return null
        val reserve = when {
            last.reps < p.reps -> last.rir?.let { it - (p.reps - last.reps) } ?: -(p.reps - last.reps)
            else -> last.rir?.let { it + (last.reps - p.reps) } ?: if (last.reps > p.reps) p.rir + (last.reps - p.reps) else null
        }
        val plus = p.top && done.size == p.sets - 1
        if (ex.load == LoadKind.TIMED) return NextSet(last.weight, p.reps, 0, null, p.rir, plus, p.calibrate)
        // The test: the next attempt after a made one; after a miss the test is over (a heavier one would miss too).
        p.attempts?.let { at ->
            val made = done.last().reps >= 1
            val next = at.getOrNull(done.size)?.takeIf { made } ?: return null
            return NextSet(next, 1, if (next > last.weight) 1 else 0, null, 0, false, false)
        }
        // The taper keeps the weight: a set with reps to spare is no reason to go heavier days before the test.
        if (p.phase == Phase.TAPER && !p.calibrate) return NextSet(last.weight, p.reps, 0, reserve, p.rir, false, false)
        val adj = adjustAfterSet(ex, p, last, bodyWeight, done.size - 1)
        return if (adj != null) NextSet(adj.weight, adj.reps, if (adj.heavier) 1 else -1, reserve, p.rir, plus, p.calibrate)
        else NextSet(last.weight, p.reps, 0, reserve, p.rir, plus, p.calibrate)
    }

    fun adjustAfterSet(ex: Exercise, p: Prescription, last: DoneSet, bodyWeight: Double = 75.0, index: Int = 0): Adjustment? {
        if (ex.load == LoadKind.TIMED || last.reps <= 0) return null
        val step = ex.stepAt(last.weight)
        val rir = assumedRir(last, index, p)
        val e1rm = OneRm.estimate(effectiveLoad(ex, last.weight, bodyWeight), last.reps, rir)
        // No hint of help to whoever the set shows does five and more with the body alone — nor, with the body alone in
        // the plan, after a tired set of three or more: that is a set, not a reason for a band. Failing at two is.
        val ownSet = ex.assisted && !p.calibrate && (p.weight ?: -1.0) >= 0 && last.weight >= 0 && last.reps + rir >= 3
        val lowest = if (ownSet) 0.0 else lightest(ex, bodyWeight, e1rm)
        if (p.calibrate) {
            val raw = toWeight(ex, OneRm.loadFor(e1rm, p.reps, p.rir), bodyWeight)
            val capped = min(raw, max(last.weight + step, last.weight + abs(effectiveLoad(ex, last.weight, bodyWeight)) * 0.3))
            // Not past the gym's heaviest.
            val w = ex.atMost(max(lowest, floorTo(capped, ex.stepAt(capped), ex.stepFrom)))
            return if (abs(w - last.weight) < step / 2) null else Adjustment(w, p.reps, w > last.weight)
        }
        // Reserve as actually done: missed reps count as negative reserve, extra reps as extra reserve.
        val actual = when {
            last.reps < p.reps -> (last.rir ?: 0) - (p.reps - last.reps)
            else -> (last.rir ?: p.rir) + (last.reps - p.reps)
        }
        if (abs(p.rir - actual) < 2) return null
        val planned = p.weight ?: last.weight
        val raw = toWeight(ex, OneRm.loadFor(e1rm, p.reps, p.rir), bodyWeight)
        // ±10 % of the total load the plan asked for (body weight included for body-weight exercises).
        // Once a set at a heavier weight (the earlier hint) still shows reserve, the next step is measured from that
        // set: each step is backed by a set at that weight. Never beyond +20 % of the plan in one session — nor below a
        // set done far heavier than the plan (a third and more): the bounds were then empty and the hint crashed.
        val plannedLoad = effectiveLoad(ex, planned, bodyWeight)
        val anchor = max(plannedLoad, effectiveLoad(ex, last.weight, bodyWeight))
        val lo = toWeight(ex, anchor * 0.9, bodyWeight) - 1e-9
        val hi = max(lo, toWeight(ex, min(anchor * 1.1, plannedLoad * 1.2), bodyWeight) + 1e-9)
        val bounded = raw.coerceIn(lo, hi)
        // Nearest weight on the step grid that stays within ±10 % of the plan (and that the gym has); none — no hint.
        val down = floorTo(bounded, ex.stepAt(bounded), ex.stepFrom)
        val up = down + ex.stepAt(down)
        val w = listOf(down, up).filter { it in lo..hi && it >= min(lowest, last.weight) && ex.fits(it) }.minByOrNull { abs(it - raw) } ?: return null
        // The way the set says: never heavier after a set harder than planned (12 × 11 to failure with 16 × 11 planned
        // said «16»: the bounds from the plan were above the set), never lighter after an easier one.
        val harder = actual < p.rir
        if (harder && w > last.weight + 1e-9 || !harder && w < last.weight - 1e-9) return null
        return when {
            w <= last.weight - step + 1e-9 -> Adjustment(w, p.reps, false)
            w >= last.weight + step - 1e-9 -> Adjustment(w, p.reps, true)
            else -> null
        }
    }
}
