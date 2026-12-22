package forma.core.load

import forma.core.load.LoadStory.Level
import forma.core.load.LoadStory.Zone
import forma.core.text.Ru
import kotlin.math.roundToInt

/** The load numbers in words, with this person's own numbers in them. */
object LoadExplain {
    /** What one unit of load is. */
    const val UNITS = "Нагрузка тренировки — это её оценка от 1 до 10, умноженная на минуты. Час лёгкого бега на 4 даёт 240, " +
        "час в зале на 7 даёт 420."

    private fun r(x: Double) = x.roundToInt()

    /** Thousands with a space: "1 240". */
    fun n(x: Double): String {
        val s = r(x).toString()
        return if (s.length > 3) s.dropLast(3) + " " + s.takeLast(3) else s
    }

    fun fitness(s: LoadStory.Story): String {
        val f = s.today.fitness
        val trend = when {
            s.fitnessChange == null -> ""
            s.fitnessChange > 5 -> " За 4 недели ${Ru.pct(s.fitnessChange)}."
            s.fitnessChange < -5 -> " За 4 недели ${Ru.pct(s.fitnessChange)}, тренировок стало меньше."
            else -> " За 4 недели почти не изменилась."
        }
        val early = if (!s.history) " Пока тренировок мало, число примерное. Оно уточнится за 2–3 недели." else ""
        return "Тренированность ${r(f)}, это твоя обычная нагрузка в день за последние 6\u00A0недель, около ${n(f * 7)} в неделю.$trend$early"
    }

    /**
     * Fatigue against fitness by the same lines as the zones (freshness below −10 % / above +10 %), so the words never say
     * "heavier than usual" while the zone says "balance".
     */
    fun fatigue(s: LoadStory.Story): String {
        val d = s.today
        val vs = when {
            d.fitness < 1e-6 -> ""
            d.formPct < -10 -> " Последняя неделя тяжелее привычной."
            d.formPct > LoadStory.FRESH -> " Последняя неделя легче привычной."
            else -> " Неделя как обычно."
        }
        return "Усталость ${r(d.fatigue)}, это нагрузка в день за последние 7\u00A0дней. Уходит за 2–3\u00A0дня отдыха.$vs"
    }

    fun freshness(s: LoadStory.Story): String =
        if (!s.history) "Свежесть появится через две недели, когда наберётся хотя бы четыре тренировки."
        else "Свежесть ${Ru.pct(s.today.formPct)}. В минусе усталости больше обычного, в плюсе силы есть. Немного в минусе нормально."

    fun zoneTitle(z: Zone): String = when (z) {
        Zone.REST -> "Нужен отдых"
        Zone.BUILDING -> "Идёт нагрузка"
        Zone.BALANCE -> "Равновесие"
        Zone.FRESH -> "Силы есть"
        Zone.DETRAINING -> "Долгий отдых"
    }

    fun zoneText(s: LoadStory.Story): String {
        val line = Ru.pct(s.personal.restBelow)
        return when (s.zone ?: return "") {
            Zone.REST -> "Свежесть ниже твоей линии отдыха ($line). В таком состоянии тренировки у тебя чаще не получаются. " +
                "Отдохни день-два или сделай лёгкую тренировку, потом — как обычно." + since(s)
            Zone.BUILDING -> "Усталость есть, но свежесть выше линии отдыха ($line). Это рабочая усталость: от неё тренированность и растёт. Тренируйся по плану."
            Zone.BALANCE -> "Нагрузка и отдых в равновесии. Тренируйся по плану."
            Zone.FRESH -> "Силы есть: хорошее время для тяжёлой тренировки, контрольного забега или попытки рекорда."
            Zone.DETRAINING -> "Отдыхаешь дольше обычного, и тренированность начинает уходить." + since(s) + " Пора вернуться к тренировкам."
        }
    }

    private fun since(s: LoadStory.Story) = when (val d = s.daysSinceTraining) {
        null, 0 -> ""
        else -> " Последняя тренировка — ${Ru.days(d)} назад."
    }

    /** Where the rest line comes from. */
    fun personal(p: LoadStory.Personal): String = when {
        p.learned -> "Линия отдыха — твоя, ${Ru.pct(p.restBelow)}, ниже неё лучше отдохнуть. Там не получились ${p.badBelow} из ${p.judgedBelow} тренировок, выше ${p.badAbove} из ${p.judgedAbove}."
        p.bad >= 3 && p.good >= 3 -> "Неудачные тренировки (${p.bad} из ${p.bad + p.good}) с усталостью не связаны. Проверь сон, еду и веса. Линия отдыха пока общая, ${Ru.pct(p.restBelow)}."
        else -> "Линия отдыха пока общая, ${Ru.pct(p.restBelow)}. Ниже неё лучше отдохнуть, с новыми тренировками она подстроится под тебя."
    }

    fun level(w: LoadStory.Week): String = when (w.level) {
        Level.NONE -> "без тренировок"
        Level.LIGHT -> "легче обычной"
        Level.USUAL -> "обычная"
        Level.MORE -> "выше обычной"
        // What the week was, not a forecast (research spike-label, Denis's decision of 25 November: «резкий скачок» without
        // scare words).
        Level.SPIKE -> "намного выше обычной"
        Level.ONGOING -> "неделя идёт"
    }

    /** By how much the week is above its usual one, "45 %" (a no-break space before the sign). */
    private fun over(w: LoadStory.Week): String = "${r(((w.ratio ?: 1.0) - 1) * 100)}\u00A0%"

    fun week(w: LoadStory.Week): String = buildString {
        append(n(w.load))
        if (w.trainingDays > 0) append(" · ${Ru.days(w.trainingDays)}")
        w.ratio?.takeIf { w.level != Level.NONE && w.level != Level.ONGOING }?.let {
            append(" · ${r(it * 100)} % от обычной" + if (w.soFar) " к этому дню" else "")
        }
        w.lowestPct?.let { append(" · самая низкая свежесть ${Ru.pct(it)}") }
    }

    /** What the week level means; null when there is nothing to say. */
    fun levelNote(w: LoadStory.Week): String? = when (w.level) {
        // What happened and plain advice, not a prediction of overload (research spike-label, 25 November: the ratio to the
        // usual week does not foretell injury, and «Так чаще всего и перегружаются» met Denis's first full week by plan).
        Level.SPIKE -> "На ${over(w)} больше обычной недели" + (if (w.soFar) " к этому дню" else "") + ": следующую неделю лучше не наращивать."
        Level.LIGHT -> "За лёгкую неделю форма почти не теряется."
        // Monday's one session, or a Thursday of someone who trains at weekends: either way the usual days are still ahead.
        Level.ONGOING -> "Сравнение появится после дней, когда ты обычно тренируешься."
        else -> null
    }

    /**
     * The line at the top of «Прогресс» for the week under way, null when there is none: only a week above both the usual
     * week and the plan's full week ([LoadStory.Story.warn]), with the number and the advice of its own line ([levelNote]).
     */
    fun alert(s: LoadStory.Story): String? = s.weeks.lastOrNull()?.takeIf { s.warn }?.let {
        "Эта неделя на ${over(it)} больше обычной к этому дню: следующую неделю лучше не наращивать."
    }

    fun usual(s: LoadStory.Story): String? = s.usualWeek?.let {
        val scale = "До +30\u00A0% это «выше обычной», дальше «намного выше обычной»."
        when {
            s.usualFromPlan && s.ownWeeks < LoadStory.FULL_WEEKS -> "Твоя обычная неделя около ${n(it)}, столько просит твой план. Своих полных недель пока мало. $scale"
            // Four weeks and more, short of the plan through missed sessions (research spike-label, 25 November).
            s.usualFromPlan -> "Твоя обычная неделя около ${n(it)}, столько просит твой план. Последние недели легче плана. $scale"
            else -> "Твоя обычная неделя около ${n(it)}, это середина последних недель без болезни и пауз. $scale"
        }
    }

    /**
     * A dip in words. Its lowest is a morning's (the day before's numbers), dated so: not to be read as the freshness now,
     * which [now] says (today's, as «Сегодня» shows it) while the dip goes on.
     */
    fun dip(d: LoadStory.Dip, now: Double? = null): String {
        val low = "ниже всего ${Ru.pct(d.lowestPct)} утром ${Ru.date(d.lowestDay)}"
        val rest = if (d.restDays > 0) "дней без тренировок: ${d.restDays}" else "без дня отдыха"
        return if (d.recovered == null) {
            when {
                // Today's own freshness is the lowest: no morning to name, and no "lowest" above "now".
                d.lowestNow && d.from == d.lowestDay -> "Сегодня свежесть ушла ниже линии отдыха: ${Ru.pct(d.lowestPct)}."
                d.lowestNow -> "С ${Ru.date(d.from)} ты ниже линии отдыха, и свежесть ещё падает: сейчас ${Ru.pct(d.lowestPct)}, ниже, чем за эти дни."
                else -> "С ${Ru.date(d.from)} ты ниже линии отдыха, $low" + (now?.let { ", сейчас ${Ru.pct(it)}" } ?: "") + "."
            } + " Отдохни день-два или сделай лёгкую тренировку" + (if (d.from == d.lowestDay && d.lowestNow) "." else " ($rest).")
        } else "${Ru.dates(d.from, d.to)} свежесть была ниже линии отдыха, $low. Вернулась к ${Ru.date(d.recovered)}, $rest."
    }

    fun noDips(weeks: Int) = "За ${Ru.weeks(weeks)} свежесть ни разу не опускалась ниже линии отдыха."
}
