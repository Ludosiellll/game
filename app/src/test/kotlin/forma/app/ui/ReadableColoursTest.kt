package forma.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import forma.app.ui.theme.Looks
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 22 December: the third grey («100 граммами» under a figure, the days of rest) was 3.7 : 1 on black and 2.8 : 1 on
 * white, at 11–13 sp. Small text is read at 4.5 : 1 and better (WCAG AA), on the page and on a raised field.
 */
class ReadableColoursTest {
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun smallTextIsReadableInEveryLook() {
        for (look in Looks.all) with(look.palette) {
            for ((name, ink) in listOf("text" to text, "text2" to text2, "text3" to text3)) for (field in listOf(bg, surface, surface2)) {
                assertTrue(contrast(ink, field) >= 4.5, "${look.id}: $name is ${contrast(ink, field)} on a field of the screen")
            }
            assertTrue(contrast(text2, bg) > contrast(text3, bg), "${look.id}: the second grey stands before the third")
        }
    }
}
