package forma.app.ui

import forma.app.ui.screens.lapSaid
import forma.app.ui.screens.runAhead
import forma.app.ui.screens.runBehind
import forma.core.model.RunGoal
import forma.core.run.Lap
import forma.core.run.RunPlan
import forma.core.run.RunState
import forma.core.run.SegmentKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The run as one line: what stands behind and ahead of the part going on, and what is said of a lap. */
class RunLineTest {
    private val w = RunPlan.goalPace(RunState(runs = 12, walkStage = -1, vdot = 48.0), RunGoal(1500, 330), 205)
    private val reps = w.segments.withIndex().filter { it.value.kind == SegmentKind.WORK }
    private fun String?.plain() = this?.replace('\u00A0', ' ')

    @Test fun nothingIsBehindTheWarmUpAndTheRestIsAhead() {
        assertEquals(emptyList(), runBehind(w, 0, emptyList()))
        val ahead = runAhead(w, 0)
        assertEquals(3, ahead.size, "the first rep, the others, the cool-down: $ahead")
        assertTrue(ahead.last().first.startsWith("Заминка"), "$ahead")
    }

    @Test fun repsBehindStandWithTheirTimes() {
        val laps = listOf(43.2, 44.4, 43.9).mapIndexed { i, s -> Lap(s, 44.0, 46.0, number = 1, of = 1, rep = i + 1) }
        val behind = runBehind(w, reps[3].index, laps)
        assertTrue(behind.first().first.startsWith("Разминка"), "$behind")
        assertEquals("43, 44, 44 с", behind.last().second.plain())
        // No press all the way: how many of them, without times made up.
        assertEquals("из ${reps.size}", runBehind(w, reps[3].index, emptyList()).last().second.plain())
    }

    @Test fun theLastPartHasNothingAhead() = assertEquals(emptyList(), runAhead(w, w.segments.lastIndex))

    @Test fun aLapIsSaidAgainstItsTarget() {
        assertEquals("в темпе", lapSaid(Lap(45.0, 44.0, 46.0)))
        assertEquals("быстрее на 1 с", lapSaid(Lap(43.0, 44.0, 46.0)).plain())
        assertEquals("медленнее на 2,5 с", lapSaid(Lap(48.5, 44.0, 46.0)).plain())
        assertEquals("", lapSaid(Lap(45.0)), "no target, nothing to say")
    }
}
