package forma.app.ui

import forma.app.ui.screens.lastSetRule
import forma.app.ui.screens.prescriptionRest
import forma.core.strength.Prescription
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 23 November, a review of the squat screen as a lifter sees it between sets: «в последнем сколько сможешь» (read as «to
 * failure»), «Заканчивай подход, когда можешь ещё 3 раза» and «Остановись, когда сможешь ещё 2» on one screen. Now the
 * base sets have one rule on the exercise's card, and the last set its own in the same place.
 */
class LastSetRuleTest {
    @Test fun oneRuleForTheSetsAndOneForTheLast() {
        val p = Prescription(82.5, 6, 3, 3, calibrate = false, top = true, topRir = 2)
        val line = prescriptionRest(p, timed = false)
        assertEquals("Стоп, когда можешь ещё\u00A03.", line)
        assertTrue("сколько сможешь" !in line)
        val last = lastSetRule(p)
        assertTrue("6\u00A0раз или больше" in last && "ещё\u00A02" in last, last)
        assertTrue("ещё\u00A01" in lastSetRule(p.copy(topRir = 1)))
        // Two left only on legs before a hard run: said why then, and only then.
        assertEquals("6\u00A0раз или больше. Стоп, когда можешь ещё\u00A02. Побереги ноги, скоро тяжёлый бег.", last)
        assertEquals("6\u00A0раз или больше. Стоп, когда можешь ещё\u00A01.", lastSetRule(p.copy(topRir = 1)))
    }
}
