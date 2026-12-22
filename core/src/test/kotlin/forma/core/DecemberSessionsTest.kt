package forma.core

import forma.core.model.Catalog
import forma.core.strength.DoneSet
import forma.core.strength.HoldReason
import forma.core.strength.Outcome
import forma.core.strength.Progression
import forma.core.strength.RirScale
import forma.core.strength.SlotRole
import forma.core.strength.SlotSpec
import forma.core.strength.SlotState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * One real lifter's sessions of December (30.11–18.12.2026), read by the rules he set himself: a set heavier than the
 * plan and weights changed between the sets count in his favour, and the reps really done are never asked for less.
 */
class DecemberSessionsTest {
    private val bw = 73.0
    private val row = Catalog["cable_row"].copy(step = 4.0, fineStep = null)
    private val rowSpec = SlotSpec("cable_row", 3, 8, 10, 2, 120, SlotRole.SECONDARY)

    /** 18.12, the first week of a block: planned 68 × 8 with three left; 60 × 11 «ещё 4», then 84 × 5 «ещё 4», 76 × 8 «ещё 3». */
    @Test fun aLighterFirstSetOnTheWayUpIsNoMiss() {
        val st = SlotState(68.0, 8, sessions = 4, linear = false)
        val p = Progression.prescribe(row, rowSpec, st, rirOffset = 1, bodyWeight = bw)
        val ev = Progression.evaluate(row, rowSpec, st, p, listOf(DoneSet(60.0, 11, 4), DoneSet(84.0, 5, 4), DoneSet(76.0, 8, 3)), bw)
        assertEquals(76.0 to 8, ev.state.weight to ev.state.reps, "${ev.outcome}")
        assertIs<Outcome.AddWeight>(ev.outcome)
        assertEquals(0, ev.state.stalls)
    }

    /** A lighter first set and the rest at the plan, made: the session is made, not «почти получилось» with a stall. */
    @Test fun aRampToThePlannedWeightIsMade() {
        val st = SlotState(68.0, 8, stalls = 1, sessions = 4, linear = false)
        val p = Progression.prescribe(row, rowSpec, st, bodyWeight = bw)
        val ev = Progression.evaluate(row, rowSpec, st, p, listOf(DoneSet(60.0, 10, 4), DoneSet(68.0, 8, 3), DoneSet(68.0, 9, 1)), bw)
        assertTrue(ev.state.weight!! > 68.0 || ev.state.reps > 8, "${ev.outcome}")
        assertEquals(0, ev.state.stalls)
    }

    /** What stays a miss: lighter after the plan's weight did not go, a far lighter set, a first set short of the reps. */
    @Test fun aLighterSetThatIsNoRampStaysAMiss() {
        val st = SlotState(68.0, 8, sessions = 4, linear = false)
        val p = Progression.prescribe(row, rowSpec, st, bodyWeight = bw)
        fun out(vararg s: DoneSet) = Progression.evaluate(row, rowSpec, st, p, s.toList(), bw).outcome
        for (o in listOf(
            out(DoneSet(68.0, 7, 0), DoneSet(64.0, 8, 1), DoneSet(64.0, 8, 0)),
            out(DoneSet(40.0, 10, 5), DoneSet(68.0, 8, 1), DoneSet(68.0, 8, 0)),
            out(DoneSet(60.0, 6, 1), DoneSet(68.0, 8, 1), DoneSet(68.0, 8, 0)),
            out(DoneSet(60.0, 10, 4), DoneSet(76.0, 4, 0), DoneSet(68.0, 6, 0)),
        )) assertTrue(o !is Outcome.AddWeight && o !is Outcome.AddReps && o !is Outcome.Jump, "$o")
    }

    /** 18.12, shoulder press: planned 75 × 6; 8, 8 and 7 to failure. Seven in every set: not «снова 6». */
    @Test fun repsMadeInEverySetAreTheNextTarget() {
        val ex = Catalog["machine_shoulder_press"].copy(step = 5.0, fineStep = null)
        val spec = SlotSpec("machine_shoulder_press", 3, 5, 8, 2, 150, SlotRole.MAIN)
        val st = SlotState(75.0, 6, sessions = 5, linear = false)
        val p = Progression.prescribe(ex, spec, st, rirOffset = 1, bodyWeight = bw)
        val ev = Progression.evaluate(ex, spec, st, p, listOf(DoneSet(75.0, 8, 1), DoneSet(75.0, 8, 2), DoneSet(75.0, 7, 0)), bw)
        assertEquals(75.0 to 7, ev.state.weight to ev.state.reps, "${ev.outcome}")
        assertIs<Outcome.AddReps>(ev.outcome)
        // The target exactly, the last set to failure: the weight is held as before.
        val held = Progression.evaluate(ex, spec, st, p, listOf(DoneSet(75.0, 6, 1), DoneSet(75.0, 8, 2), DoneSet(75.0, 6, 0)), bw)
        assertEquals(HoldReason.CONSOLIDATE, assertIs<Outcome.Hold>(held.outcome).reason)
    }

    private val pull = Catalog["lat_pulldown"].copy(step = 4.0, fineStep = null)
    private val pullSpec = SlotSpec("lat_pulldown", 2, 8, 10, 2, 120, SlotRole.SECONDARY)

    /**
     * Lat pulldown, range 8–10: planned 92 × 7 twice, done at 80–88 (30.11) and 85 × 8, 80 × 9 to failure (3.12). The
     * plan went to 92 × 5, held up by a set of early November: the weight comes to the range instead.
     */
    @Test fun lighterTwiceComesBackToTheRange() {
        val st = SlotState(92.0, 7, misses = 1, sessions = 7, linear = false)
        val p = Progression.prescribe(pull, pullSpec, st, bodyWeight = bw)
        val ev = Progression.evaluate(pull, pullSpec, st, p, listOf(DoneSet(85.0, 8, 1), DoneSet(80.0, 9, 0)), bw, recentBest = 145.9)
        assertTrue(ev.state.weight!! in 80.0..84.0, "${ev.outcome}")
        assertEquals(8, ev.state.reps, "${ev.outcome}")
        assertIs<Outcome.Reduce>(ev.outcome)
    }

    /** Lighter after a break, the reps below the range go up to it as far as the estimate has them: 84 × 8, not 84 × 5. */
    @Test fun aBreakBringsTheRepsBackToTheRange() {
        val st = SlotState(92.0, 5, sessions = 8, linear = false)
        val back = Progression.prescribe(pull, pullSpec, st, e1rm = 123.4, bodyWeight = bw, daysSinceLast = 21)
        assertEquals(84.0 to 8, back.weight to back.reps)
        // No break: as kept.
        val usual = Progression.prescribe(pull, pullSpec, st, e1rm = 123.4, bodyWeight = bw, daysSinceLast = 7)
        assertEquals(92.0 to 5, usual.weight to usual.reps)
        // No more than the estimate gives.
        val weak = Progression.prescribe(pull, pullSpec, st, e1rm = 105.0, bodyWeight = bw, daysSinceLast = 21)
        assertTrue(weak.reps in 5..6, "$weak")
    }

    /**
     * Егор, 22.12, seventeen days off: pull-ups with the body alone, 5, 5, 5 done, came back as 2. A weight comes down 5 %
     * and keeps its reps; where the body is the weight, the reps come down by what that 5 % is worth, not to a careful
     * estimate less the reserve.
     */
    @Test fun pullUpsAfterABreakComeDownByWhatTheBreakTakes() {
        val ex = Catalog["pullup"]
        val spec = SlotSpec("pullup", 3, 5, 8, 2, 180, SlotRole.MAIN)
        val st = SlotState(0.0, 5, sessions = 8)
        fun back(days: Long, offset: Int = 1) = Progression.prescribe(ex, spec, st, rirOffset = offset, e1rm = 69.85, bodyWeight = 56.0, daysSinceLast = days)
        assertEquals(0.0 to 5, back(7).let { it.weight to it.reps })
        assertEquals(0.0 to 3, back(17).let { it.weight to it.reps })
        // A longer break takes more, and never more than there is.
        assertTrue(back(40).reps in 1..2, "after 40 days: ${back(40).reps}")
        assertTrue(back(17, offset = 0).reps in 3..4)
    }

    /** The app says «Стоп, когда можешь ещё 2»: whoever stopped so, short of the target, did not run out. */
    @Test fun aSetStoppedAsToldIsNoEvidenceOfOverRating() {
        assertNull(RirScale.pairOf(listOf(DoneSet(30.0, 8, 1), DoneSet(30.0, 6, 2)), 8))
        assertNull(RirScale.pairOf(listOf(DoneSet(100.0, 8, 1), DoneSet(100.0, 7, 2)), 8))
        // Short even with what was said to be left: that much was there, no more.
        assertEquals(RirScale.Pair(16, 3, 13, 1), RirScale.pairOf(listOf(DoneSet(9.0, 16, 3), DoneSet(9.0, 12, 1)), 16))
        // After a set to failure the next ones are the fatigue of that failure.
        assertNull(RirScale.pairOf(listOf(DoneSet(90.0, 10, 2), DoneSet(90.0, 10, 0), DoneSet(90.0, 7, 0)), 10))
        assertNull(RirScale.pairOf(listOf(DoneSet(80.0, 8, 2), DoneSet(90.0, 6, 0), DoneSet(80.0, 6, 1)), 8))
    }
}
