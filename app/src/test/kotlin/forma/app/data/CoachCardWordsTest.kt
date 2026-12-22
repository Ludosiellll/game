package forma.app.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 22 December, Denis's swapped days: the card said «Почему: По просьбе человека перенести день ног». A reason that talks
 * about the reader as someone else is not shown, and a refusal keeps the names of the model's calls to itself.
 */
class CoachCardWordsTest {
    @Test fun aReasonAboutThePersonIsNotShown() {
        assertNull(CoachActions.reason("По просьбе человека перенести день ног на сегодня"))
        assertNull(CoachActions.reason("Хочет сделать ноги сегодня"))
        assertNull(CoachActions.reason("  "))
        assertNull(CoachActions.reason(null))
        assertEquals("Вчера был тяжёлый бег, ногам нужен день", CoachActions.reason("Вчера был тяжёлый бег, ногам нужен день"))
        // «Не хочешь» in the middle of a reason on «ты» stays.
        assertEquals("Так ты не хочешь пропускать ноги", CoachActions.reason("Так ты не хочешь пропускать ноги"))
    }

    @Test fun aRefusalIsSaidWithoutTheNamesOfCalls() {
        assertEquals(
            "Сначала добавь день зала, потом повтори.",
            CoachActions.forPerson("Сначала добавь день зала (set_week), потом повтори."),
        )
        assertEquals("Могу поставить лёгкую пробежку.", CoachActions.forPerson("Могу поставить лёгкую пробежку (pace easy)."))
        // Brackets with words or numbers for the person stay.
        assertEquals("Цель (100 кг) близко.", CoachActions.forPerson("Цель (100 кг) близко."))
    }
}
