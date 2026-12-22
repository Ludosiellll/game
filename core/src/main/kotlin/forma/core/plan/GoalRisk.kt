package forma.core.plan

import forma.core.model.LiftGoal
import forma.core.model.RunGoal
import forma.core.text.Ru

/**
 * What a change costs the person's goals, said before it is made — with what would keep the goal instead. The change
 * stays theirs to make; only it is not made blind.
 *
 * - Without running VO2max drops about 7 % in 2–3 weeks and 15 % by 2–3 months (Coyle et al. 1984).
 * - The least that keeps what was built: endurance with two sessions a week at the same intensity, strength (young people)
 *   with one session a week, a set per exercise, as heavy as before (Spiering et al. 2021, JSCR). Keeping is not
 *   gaining: the goal does not come nearer on it.
 */
object GoalRisk {
    private fun runGoalWords(g: RunGoal) = "${g.meters} м за ${Ru.clock(g.seconds)}"

    private fun liftGoalWords(g: LiftGoal, name: String) = "$name ${Ru.kg(g.kg)} кг"

    /** A week of [runs] runs and [lifts] gym sessions against the goals: what it costs, or null when it keeps them. */
    fun week(runGoal: RunGoal?, liftGoal: LiftGoal?, liftName: String?, runs: Int, lifts: Int, goalLiftDays: Int? = null): String? {
        val out = mutableListOf<String>()
        if (runGoal != null && runs == 0) {
            out += "Цель по бегу (${runGoalWords(runGoal)}) останется без бега, за 2–3\u00A0недели форма упадёт примерно на 7\u00A0%. Удержат её 2 пробежки в неделю."
        } else if (runGoal?.middleDistance == true && runs == 1) {
            out += "Одна пробежка в неделю — мало для ${runGoal.meters} м, прогресс почти встанет. Нужны хотя бы 2."
        }
        if (liftGoal != null && liftName != null) {
            if (lifts == 0) {
                out += "Цель в зале (${liftGoalWords(liftGoal, liftName)}) останется без тренировок, через несколько недель сила начнёт уходить. " +
                    "Удержит её одна силовая в неделю с тяжёлым подходом."
            } else if (goalLiftDays == 0) {
                out += "В новой неделе нет тренировки с упражнением цели (${liftGoalWords(liftGoal, liftName)}): к ней не приблизиться."
            }
        }
        return out.joinToString(" ").ifEmpty { null }
    }

    /** The goal's lift taken out of the plan, or swapped for another ([to]) — at [left] places it stays in. */
    fun liftGone(g: LiftGoal, name: String, left: Int, to: String? = null): String? {
        if (left > 0) return null
        return (if (to != null) "После замены цель в зале «$name» ${Ru.kg(g.kg)} кг не на чем тренировать. Потом поставь новую на «$to»."
        else "Без «$name» цель в зале ${Ru.kg(g.kg)} кг не на чем тренировать. Лучше замени его похожим и перенеси цель.")
    }

    /** Fewer sets of the goal's lift than the goal's plan has ([from] → [to]). */
    fun liftCut(g: LiftGoal, name: String, from: Int, to: Int): String? {
        if (to >= from) return null
        return "Меньше подходов «$name», медленнее к цели ${Ru.kg(g.kg)} кг. Если тренировка длинная, лучше убери подход у второстепенного упражнения."
    }

    /** The goal's lift moved to reps of [repMin] and more: no longer heavy work, the max grows slower. */
    fun liftReps(g: LiftGoal, name: String, repMin: Int): String? {
        if (repMin <= 6) return null
        return "С повторами от $repMin максимум «$name» растёт медленнее. Для цели ${Ru.kg(g.kg)} кг оставь 3–6\u00A0повторов хотя бы в одной тренировке."
    }

    /** Shorter rests between the goal lift's sets ([sec]). */
    fun liftRest(g: LiftGoal, name: String, sec: Int): String? {
        if (sec >= 120) return null
        return "С отдыхом меньше 2\u00A0минут следующие подходы «$name» выйдут слабее. Для цели ${Ru.kg(g.kg)} кг отдыхай 2–3\u00A0минуты и больше."
    }

    /** The goal lift's working weight down [from] → [to] by a tenth or more. */
    fun liftDown(g: LiftGoal, name: String, from: Double, to: Double): String? {
        if (from <= 0 || to >= from * 0.9) return null
        val pct = ((1 - to / from) * 100).toInt()
        return "Вес «$name» ниже на $pct\u00A0%, это отложит цель ${Ru.kg(g.kg)} кг на несколько недель. Если дело в усталости, лучше «Так себе» или лёгкая неделя."
    }

    /**
     * A pause of [days] days from today, with the goals' dates [runDaysToDate] and [liftDaysToDate] days on. A date
     * inside the pause is said whatever its length (the race or the test day would quietly pass); a week or more is
     * said when a date is near after it.
     */
    fun pause(days: Int, runGoal: RunGoal?, runDaysToDate: Long?, liftGoal: LiftGoal?, liftDaysToDate: Long?, liftName: String? = null): String? {
        val out = mutableListOf<String>()
        if (runGoal != null && runDaysToDate != null) {
            if (runDaysToDate in 0 until days) {
                out += if (runDaysToDate > 0) "Забег (${runGoalWords(runGoal)}) через ${runDaysToDate} ${Ru.plural(runDaysToDate, "день", "дня", "дней")} попадёт в паузу. Сделай её короче или перенеси дату забега."
                    else "Забег (${runGoalWords(runGoal)}) сегодня попадёт в паузу. Начни её завтра или перенеси дату забега."
            } else if (days >= 7 && runDaysToDate in 0..(days + 28L)) {
                out += "До забега (${runGoalWords(runGoal)}) ${runDaysToDate} ${Ru.plural(runDaysToDate, "день", "дня", "дней")}: после паузы на подготовку останется мало времени."
            }
        }
        if (liftGoal != null && liftDaysToDate != null) {
            val what = liftName?.let { liftGoalWords(liftGoal, it) } ?: "${Ru.kg(liftGoal.kg)} кг"
            if (liftDaysToDate in 0 until days) {
                out += "День проверки цели ($what) попадёт в паузу. Сделай её короче или поставь дату позже."
            } else if (days >= 7 && liftDaysToDate in 0..(days + 28L)) {
                out += "До даты цели в зале ${liftDaysToDate} ${Ru.plural(liftDaysToDate, "день", "дня", "дней")}: паузу лучше короче или дату позже."
            }
        }
        return out.joinToString(" ").ifEmpty { null }
    }

    /**
     * The last calf work taken out of the plan with a race goal: the calves push off every stride and guard the Achilles
     * (Dorn et al. 2012; Mahieu et al. 2006), and squats and presses hardly load them.
     */
    fun calvesGone(runGoal: RunGoal?): String? {
        runGoal ?: return null
        return "Икры дают толчок в беге, а присед их почти не нагружает. Для цели ${runGoalWords(runGoal)} хватит 2–3\u00A0подходов подъёмов на носки раз в неделю."
    }

    /** A race goal set on a week with [runs] runs: none — nothing trains it; one for a middle distance — too little. */
    fun runGoalWithoutRuns(g: RunGoal, runs: Int): String? = when {
        runs == 0 -> "Бега в неделе сейчас нет, поэтому к цели не приблизиться. Скажи «верни бег» или добавь его в «Ещё → Цель, дни и данные»."
        g.middleDistance && runs == 1 -> week(g, null, null, runs, 1)
        else -> null
    }

    /**
     * The goal lift's heavy work gone while it stays in the plan in the rep ranges [left] (from, to) — its lighter day
     * only: the max grows slower. Heavy is a range up to 6.
     */
    fun liftHeavyGone(g: LiftGoal, name: String, left: List<Pair<Int, Int>>): String? {
        if (left.isEmpty() || left.any { it.second <= 6 }) return null
        return "У «$name» останется только лёгкая работа от ${left.minOf { it.first }}\u00A0повторов, к цели ${Ru.kg(g.kg)} кг медленнее. " +
            "Лучше перенеси тяжёлые подходы в другой день."
    }
}
