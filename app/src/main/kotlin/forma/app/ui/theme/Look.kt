package forma.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class Palette(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val line: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val onAccent: Color,
    /** Data colours: strength (gym), endurance (running), load/fatigue. */
    val strength: Color,
    val endurance: Color,
    val load: Color,
    /** Text/icons drawn on [strength] and [endurance] fills. */
    val onData: Color,
    val good: Color,
    val warn: Color,
    val bad: Color,
    val dark: Boolean,
)

@Immutable
data class Shape(
    val radius: Dp,
    val radiusSmall: Dp,
    /** Card outline; 0 — no outline. */
    val border: Dp,
    val pill: Boolean,
    /** Sections divided by hairlines instead of cards (minimal). */
    val flat: Boolean = false,
)

@Immutable
data class Typo(
    /** Screen titles and big headings. */
    val display: FontFamily,
    val displayWeight: FontWeight,
    /** Running text and controls. */
    val text: FontFamily,
    /** Numbers: timers, weights, reps. */
    val numbers: FontFamily,
    val numbersWeight: FontWeight,
    /** Small labels in capitals with tracking. */
    val capsLabels: Boolean,
    /** Uppercase screen titles and buttons (poster). */
    val capsTitles: Boolean,
    /** Multiplier for the huge timer digits. */
    val bigNumberScale: Float,
    /** Huge uppercase titles in a heavy wide face, plain small-caps buttons (minimal). */
    val mega: Boolean = false,
)

/**
 * The paint of a session, as a metro line has its own: [fill], what is written on it ([ink]) and on a button of the ink
 * ([onInk]). A line of a pale fill has dark ink. [control]: the ground of its controls where a shade would not do.
 */
@Immutable
data class LinePaint(val fill: Color, val ink: Color, val onInk: Color = fill, private val control: Color? = null) {
    /** Words that may stand back, as far as they are still read at 4.5:1 on [fill]. */
    val soft: Color = listOf(0.78f, 0.86f, 0.94f).map { ink.copy(alpha = it) }.firstOrNull { contrast(it.compositeOver(fill), fill) >= 4.5f } ?: ink
    /** The ground of a control on the line: a shade of the line itself. */
    val shade: Color = control ?: Color.Black.copy(alpha = if (ink.luminance() < 0.5f) 0.08f else 0.2f)
        // Dark words on a fill of middle tone: a darker ground would take their contrast, a lighter one adds to it.
        .takeIf { contrast(ink, it.compositeOver(fill)) >= 4.5f } ?: Color.White.copy(alpha = 0.16f)
}

/** How far apart two colours are to read one on the other, by WCAG. */
private fun contrast(a: Color, b: Color): Float = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

/** The lines of a look: one for each gym session of the plan, in the order they are given out, and one for running. */
@Immutable
data class Lines(val blue: LinePaint, val yellow: LinePaint, val green: LinePaint, val more: List<LinePaint>, val run: LinePaint)

/** One design direction: palette, shapes and type; [lines]: the sessions' own colours, else the gym's and the run's two. */
@Immutable
data class Look(val id: String, val name: String, val note: String, val palette: Palette, val shape: Shape, val typo: Typo, val lines: Lines? = null) {
    val run: LinePaint get() = lines?.run ?: paint(palette.endurance)

    /**
     * The line of the gym session [id] among [ids], the sessions of the plan. The first upper-body day is blue, the
     * second yellow, legs green (the picture Denis chose on 22 December); a colour already given goes to no other session.
     */
    fun gym(id: String?, ids: List<String>): LinePaint {
        val l = lines ?: return paint(palette.strength)
        fun own(x: String) = when {
            x.startsWith("lower") || x.startsWith("legs") -> l.green
            x.endsWith("_b") -> l.yellow
            else -> l.blue
        }
        val all = listOf(l.blue, l.yellow, l.green) + l.more
        val given = LinkedHashMap<String, LinePaint>()
        ids.forEach { x -> given[x] = own(x).takeIf { it !in given.values } ?: all.firstOrNull { it !in given.values } ?: all[given.size % all.size] }
        return given[id] ?: id?.let(::own) ?: l.blue
    }

    private fun paint(fill: Color): LinePaint {
        val white = Color(0xFFFFFFFF)
        val black = Color(0xFF17181A)
        fun contrast(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)
        return if (contrast(fill, black) >= contrast(fill, white)) LinePaint(fill, black, white) else LinePaint(fill, white)
    }
}

object Looks {
    /** А · Карбон: near-black, lime for the gym, cyan for running, monospaced instrument digits. */
    val carbon = Look(
        "carbon", "Карбон", "Тёмный. Зал лаймовый, бег бирюзовый",
        Palette(
            bg = Color(0xFF0B0D10), surface = Color(0xFF15181D), surface2 = Color(0xFF1E232A), line = Color(0xFF2A3039),
            text = Color(0xFFF2F4F6), text2 = Color(0xFFA0A8B3), text3 = Color(0xFF828B97),
            accent = Color(0xFFC6F135), onAccent = Color(0xFF0B0D10),
            strength = Color(0xFFC6F135), endurance = Color(0xFF3DD6F5), load = Color(0xFFFF8A3D), onData = Color(0xFF0B0D10),
            good = Color(0xFF5BE38C), warn = Color(0xFFFFC94D), bad = Color(0xFFFF5C5C), dark = true,
        ),
        Shape(radius = 20.dp, radiusSmall = 12.dp, border = 0.dp, pill = true),
        Typo(Fonts.manrope, FontWeight.ExtraBold, Fonts.manrope, Fonts.mono, FontWeight.ExtraBold, capsLabels = true, capsTitles = false, bigNumberScale = 1.0f),
    )

    /** Б · Свет: cool light, cobalt for the gym, vermilion for running, thin large numbers. */
    val light = Look(
        "light", "Свет", "Светлый. Зал синий, бег оранжевый",
        Palette(
            bg = Color(0xFFF5F6F8), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEDEFF3), line = Color(0xFFE1E4EA),
            text = Color(0xFF14161A), text2 = Color(0xFF5B6170), text3 = Color(0xFF666C7B),
            accent = Color(0xFF2F5BEA), onAccent = Color(0xFFFFFFFF),
            strength = Color(0xFF2F5BEA), endurance = Color(0xFFE2582B), load = Color(0xFF9043A1), onData = Color(0xFFFFFFFF),
            good = Color(0xFF1E8E5A), warn = Color(0xFFB7791F), bad = Color(0xFFD23C3C), dark = false,
        ),
        Shape(radius = 22.dp, radiusSmall = 14.dp, border = 0.dp, pill = false),
        Typo(Fonts.onest, FontWeight.SemiBold, Fonts.onest, Fonts.onest, FontWeight.Normal, capsLabels = false, capsTitles = false, bigNumberScale = 0.82f),
    )

    /** В · Афиша: race poster — paper and ink, one signal orange, giant condensed numbers, hard rules. */
    val poster = Look(
        "poster", "Афиша", "Спортивный плакат. Огромные узкие цифры, оранжевый",
        Palette(
            bg = Color(0xFFF2F2EE), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFE6E6E0), line = Color(0xFF0A0A0A),
            text = Color(0xFF0A0A0A), text2 = Color(0xFF4A4A46), text3 = Color(0xFF5F5F5A),
            accent = Color(0xFFFF5A1F), onAccent = Color(0xFF0A0A0A),
            strength = Color(0xFFFF5A1F), endurance = Color(0xFF0E4EC8), load = Color(0xFF0A0A0A), onData = Color(0xFF0A0A0A),
            good = Color(0xFF127A3B), warn = Color(0xFFB45F00), bad = Color(0xFFD03B3B), dark = false,
        ),
        Shape(radius = 4.dp, radiusSmall = 2.dp, border = 2.dp, pill = false),
        Typo(Fonts.condensed, FontWeight.Black, Fonts.manrope, Fonts.condensed, FontWeight.Black, capsLabels = true, capsTitles = true, bigNumberScale = 1.35f),
    )

    /** Г · Тон: soft Material 3 Expressive — tonal containers, large rounded shapes. */
    val tone = Look(
        "tone", "Тон", "Мягкий Material 3: цветные плашки, крупные скругления",
        Palette(
            bg = Color(0xFFF9F9FE), surface = Color(0xFFEEEDF5), surface2 = Color(0xFFE3DFFF), line = Color(0xFFC7C5D5),
            text = Color(0xFF1C1B20), text2 = Color(0xFF474553), text3 = Color(0xFF5F5D6D),
            accent = Color(0xFF3E53C7), onAccent = Color(0xFFFFFFFF),
            strength = Color(0xFF3E53C7), endurance = Color(0xFF036A65), load = Color(0xFF9A4A13), onData = Color(0xFFFFFFFF),
            good = Color(0xFF1E7A45), warn = Color(0xFF9A4A13), bad = Color(0xFFBA1A1A), dark = false,
        ),
        Shape(radius = 28.dp, radiusSmall = 16.dp, border = 0.dp, pill = true),
        Typo(Fonts.rubik, FontWeight.SemiBold, Fonts.rubik, Fonts.rubik, FontWeight.SemiBold, capsLabels = false, capsTitles = false, bigNumberScale = 0.85f),
    )

    /**
     * Д · Минимализм (Denis, 30.10): white, black ink, one orange, huge uppercase titles, hairlines instead of cards,
     * black pill buttons (docs/design/minimal).
     */
    val minimal = Look(
        "minimal", "Минимализм", "Белый, крупные заголовки, линии вместо карточек",
        Palette(
            bg = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF1F1EF), line = Color(0xFFE3E3E1),
            text = Color(0xFF111111), text2 = Color(0xFF5C5C5C), text3 = Color(0xFF6E6E6E),
            accent = Color(0xFF111111), onAccent = Color(0xFFFFFFFF),
            strength = Color(0xFFFF4D12), endurance = Color(0xFF111111), load = Color(0xFF9B9B9B), onData = Color(0xFFFFFFFF),
            good = Color(0xFF1F8A4C), warn = Color(0xFFC46A00), bad = Color(0xFFD7372B), dark = false,
        ),
        Shape(radius = 14.dp, radiusSmall = 10.dp, border = 0.dp, pill = true, flat = true),
        Typo(Fonts.interDisplay, FontWeight.Black, Fonts.inter, Fonts.inter, FontWeight.ExtraBold, capsLabels = false, capsTitles = false, bigNumberScale = 1.1f, mega = true),
    )

    /**
     * Минимализм, тёмный: the same on black. Both keep their huge capital titles (Denis's choice, 30 October) and say the
     * small labels and buttons in ordinary letters: spaced capitals on every label read as machine-made (23 November).
     */
    val minimalDark = Look(
        "minimal_dark", "Минимализм тёмный", "Чёрный, крупные заголовки, линии вместо карточек",
        Palette(
            bg = Color(0xFF0D0D0D), surface = Color(0xFF0D0D0D), surface2 = Color(0xFF1C1C1C), line = Color(0xFF2B2B2B),
            text = Color(0xFFF4F4F2), text2 = Color(0xFFABABAB), text3 = Color(0xFF8C8C8C),
            accent = Color(0xFFF4F4F2), onAccent = Color(0xFF0D0D0D),
            strength = Color(0xFFFF5A1F), endurance = Color(0xFFF4F4F2), load = Color(0xFF8C8C8C), onData = Color(0xFF0D0D0D),
            good = Color(0xFF4CD787), warn = Color(0xFFF2B84B), bad = Color(0xFFFF5C5C), dark = true,
        ),
        Shape(radius = 14.dp, radiusSmall = 10.dp, border = 0.dp, pill = true, flat = true),
        Typo(Fonts.interDisplay, FontWeight.Black, Fonts.inter, Fonts.inter, FontWeight.ExtraBold, capsLabels = false, capsTitles = false, bigNumberScale = 1.1f, mega = true),
    )

    /**
     * Маршрут (Denis, 22 December, of three pictures): a session is a metro line of its own colour, its exercises are
     * stops, the one going on is opened in its place. Neutral ground, colour only where a session is.
     */
    val route = Look(
        "route", "Маршрут", "Тёмный. У каждой тренировки свой цвет, упражнения как остановки",
        Palette(
            bg = Color(0xFF1A1D21), surface = Color(0xFF24282D), surface2 = Color(0xFF2A2E34), line = Color(0xFF3A3F46),
            text = Color(0xFFF5F6F7), text2 = Color(0xFFB4BAC2), text3 = Color(0xFF9AA0A8),
            accent = Color(0xFFF5F6F7), onAccent = Color(0xFF17181A),
            strength = Color(0xFFFFCB05), endurance = Color(0xFFF26B62), load = Color(0xFF9AA0A8), onData = Color(0xFF17181A),
            good = Color(0xFF4CD787), warn = Color(0xFFF2B84B), bad = Color(0xFFFF8F5A), dark = true,
        ),
        Shape(radius = 18.dp, radiusSmall = 14.dp, border = 0.dp, pill = false, flat = true),
        Typo(Fonts.golos, FontWeight.ExtraBold, Fonts.golos, Fonts.golos, FontWeight.ExtraBold, capsLabels = false, capsTitles = false, bigNumberScale = 1.1f),
        Color(0xFFFFFFFF).let { white ->
            Lines(
                blue = LinePaint(Color(0xFF2466D6), white),
                yellow = LinePaint(Color(0xFFFFCB05), Color(0xFF17181A), white),
                green = LinePaint(Color(0xFF0B7F45), white),
                more = listOf(LinePaint(Color(0xFF8A4FD0), white), LinePaint(Color(0xFF007C86), white), LinePaint(Color(0xFF946034), white)),
                run = LinePaint(Color(0xFFD0312D), white),
            )
        },
    )

    val all = listOf(route, minimalDark, minimal, carbon, light, poster, tone)
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: carbon

    /** The newest of the looks the app has moved everyone to: 1 — «Минимализм» (30.10), 2 — its dark one (31.10), 3 — «Маршрут» (22.12). */
    const val DESIGN_VERSION = 3

    /** The look an install starts this version with, once: «Маршрут», whatever it had; one picked by hand after that stays. */
    fun moved(s: forma.app.data.Settings): forma.app.data.Settings =
        if (s.designVersion >= DESIGN_VERSION) s else s.copy(look = route.id, designVersion = DESIGN_VERSION)
}

val LocalLook = staticCompositionLocalOf { Looks.carbon }
