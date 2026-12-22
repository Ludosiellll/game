package forma.core

import forma.core.text.Ru
import kotlin.test.Test
import kotlin.test.assertEquals

/** 22 December: «Снова 68» on one line and «кг × 8» on the next. A number stays with its unit, the words around still wrap. */
class GlueTest {
    @Test fun aNumberStaysWithItsUnit() {
        assertEquals("Снова 68\u00A0кг\u00A0×\u00A08, потом отдых", Ru.glue("Снова 68 кг × 8, потом отдых"))
        assertEquals("7,5 круга (1538\u00A0м)", Ru.glue("7,5 круга (1538 м)"))
        assertEquals("на 10\u00A0% легче, круг 50,6\u00A0с", Ru.glue("на 10 % легче, круг 50,6 с"))
    }

    @Test fun wordsThatOnlyStartLikeAUnitAreLeftAlone() {
        assertEquals("5 мышц, 3 силовых, 2 раздела, 4 гантели", Ru.glue("5 мышц, 3 силовых, 2 раздела, 4 гантели"))
    }
}
