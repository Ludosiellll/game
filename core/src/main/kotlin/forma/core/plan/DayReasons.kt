package forma.core.plan

/**
 * Why the sessions of a day sit on it: the rules the week was laid out by ([Scheduler]), said of that one day — a hard
 * run on an upper-body day or a day without the gym, the legs on a day of easy running, the order within the day, and
 * what the days before and after hold.
 */
object DayReasons {
    /**
     * [hard]: whether a run is a hard one as things stand — after a long break the hard sessions are easy runs for a while,
     * and before running continuously every run is run/walk; the reasons follow what the day holds now.
     */
    fun of(program: Program, day: Int, hard: (PlannedSession) -> Boolean = { it.isHardRun }): List<String> =
        of(program, day, program.week.on(day), program.week.on(if (day == 1) 7 else day - 1), program.week.on(if (day == 7) 1 else day + 1), hard)

    /**
     * The reasons of [date] as its week stands: with days changed places ([swaps], [DaySwaps]) the day and the days
     * around it are read by the date — on Sunday the day after is next week's Monday, which has its own swaps or none.
     */
    fun of(program: Program, date: java.time.LocalDate, swaps: List<DaySwap>, hard: (PlannedSession) -> Boolean = { it.isHardRun }): List<String> =
        of(program, date.dayOfWeek.value, program.on(date, swaps), program.on(date.minusDays(1), swaps), program.on(date.plusDays(1), swaps), hard)

    private fun of(
        program: Program, day: Int, today: List<PlannedSession>, prev: List<PlannedSession>, next: List<PlannedSession>, hard: (PlannedSession) -> Boolean,
    ): List<String> {
        if (today.isEmpty()) return emptyList()
        // Whose week has no running hears nothing of runs, and whose has no gym nothing of the gym.
        val sessions = program.week.days.flatMap { it.sessions }
        val runs = sessions.any { it.isRun }
        val gym = sessions.any { it.kind == SessionKind.LIFT }
        fun template(s: PlannedSession) = program.templates.firstOrNull { it.id == s.templateId }
        fun legs(list: List<PlannedSession>) = list.any { it.kind == SessionKind.LIFT && template(it)?.legs != false }
        val lift = today.firstOrNull { it.kind == SessionKind.LIFT }
        val run = today.firstOrNull { it.isRun }
        val legDay = lift != null && template(lift)?.legs != false
        val out = mutableListOf<String>()
        if (run != null && hard(run)) {
            // The days around said as they are: a run-only week may hold two hard days in a row.
            val prevHard = prev.any { hard(it) }
            val nextHard = next.any { hard(it) }
            out += when {
                lift == null && !gym && prevHard -> "Накануне тоже тяжёлый бег. Разминайся дольше и спокойнее."
                lift == null && !gym && nextHard -> "Ноги свежие, накануне тяжёлого бега нет."
                lift == null && !gym -> "Ноги свежие, за день до и на следующий день тяжёлого бега нет."
                lift == null -> "В этот день нет зала, все силы тяжёлому бегу."
                // Which first — said with its reasons in the day's order card (SessionOrder), not here.
                !legDay -> "Тяжёлый бег — в день верха тела. Зал для рук и спины бегу не мешает."
                else -> "В этот день и тяжёлый бег, и зал. Что делать первым, сказано вверху экрана."
            }
            if (gym) {
                out += if (legs(prev)) "Накануне тренировка ног. Если ноги тяжёлые, разминайся дольше и спокойнее."
                else "Накануне нет тренировки ног, так что бежать будет легче."
            }
            when {
                next.isEmpty() -> out += "Завтра отдых."
                next.none { hard(it) } && !legs(next) ->
                    out += if (gym) "Завтра нет ни тяжёлого бега, ни ног в зале."
                    else "Завтра без тяжёлого бега. Ноги успеют восстановиться."
            }
            if (run.kind == SessionKind.RUN_LONG && day >= 6) out += "Длинная пробежка — в выходной, когда больше времени."
        } else if (run != null) {
            out += when {
                lift == null && !gym -> "Лёгкий бег почти не утомляет, силы останутся на тяжёлые дни."
                lift == null -> "Лёгкий бег в отдельный день почти не утомляет."
                legDay -> "Лёгкий бег — в день ног, он почти не мешает им отдохнуть."
                else -> "Лёгкий бег — в день верха, рукам и спине он не мешает."
            }
        }
        if (lift != null && run == null && legDay && runs) {
            out += if (next.any { hard(it) }) "Завтра тяжёлый бег, поэтому ноги сегодня с запасом."
            else "Завтра тяжёлого бега нет, ноги успеют отдохнуть."
        }
        if (lift != null && run == null && legDay && !runs && !legs(prev) && !legs(next)) {
            out += "Тренировки ног не идут два дня подряд, так что мышцы успевают восстановиться."
        }
        return out
    }
}
