package forma.app.data

import forma.app.sync.CoachApi
import forma.app.sync.CoachCall
import forma.app.sync.CoachTurn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The talk with the coach, kept on the phone ([SettingsStore.coachChat]): a question asked, the answer with the changes the
 * coach chose — those needing no «Принять» made at once ([CoachActions]) — and the rest accepted, declined or taken back
 * later. The screen only shows it.
 */
object CoachTalk {
    /** Messages of the talk the model reads with a question. */
    const val TURNS = 16

    /**
     * Questions go on even when the screen is left (another tab): the answer is kept and shown on return. Off the main
     * thread: the work is the repository's and the network's, and the screen follows the flows.
     */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    /** A question is being answered. */
    val busy = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * Changes are made one at a time, and once begun to the end: «Принять» tapped twice makes one change, and a screen
     * left mid-way does not leave half of one (a pause writes the settings, the plan and the gym's state).
     */
    private val changing = Mutex()

    private suspend fun <T> change(block: suspend () -> T): T = withContext(NonCancellable) { changing.withLock { block() } }

    /** Runs [block] (an accept, an undo, a forget) on the talk's own scope: it outlives the screen that asked for it. */
    fun launch(block: suspend () -> Unit) {
        scope.launch { runCatching { block() } }
    }

    /** Why the last question got no answer (said on the screen), and the question itself, to put back in the field. */
    val failed = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    /** Asks [question] in the background ([ask]); one question at a time. */
    fun send(repo: TrainingRepository, api: CoachApi, question: String, context: suspend () -> String) {
        if (question.isBlank() || busy.value) return
        busy.value = true
        failed.value = null
        scope.launch {
            try {
                ask(repo, api, question, context)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: forma.app.sync.CoachException) {
                failed.value = e.reason.text to question
            } catch (e: Exception) {
                failed.value = forma.app.sync.CoachException.Reason.FAILED.text to question
            } finally {
                busy.value = false
            }
        }
    }

    /**
     * The talk as the model reads it: the coach's messages as it is told it said them (with what the app did). It starts
     * with the person's words, and two in a row of one side (a question lost to a closed app) are one turn: the model
     * takes turns in turn.
     */
    fun history(chat: List<CoachChatMsg>): List<CoachTurn> {
        val turns = chat.takeLast(TURNS).mapNotNull { m ->
            // What the app did with the coach's changes as it stands now, not as it was when it answered: a declined or
            // accepted card is not "waiting" any more.
            val text = when {
                m.mine -> m.text
                m.acts.isNotEmpty() -> (note(m.acts) + m.text).trim()
                else -> m.said ?: m.text
            }
            text.takeIf { it.isNotBlank() }?.let { CoachTurn(if (m.mine) CoachTurn.USER else CoachTurn.MODEL, it) }
        }.dropWhile { it.role != CoachTurn.USER }
        return turns.fold(emptyList()) { acc, t ->
            val last = acc.lastOrNull()
            if (last != null && last.role == t.role) acc.dropLast(1) + last.copy(text = last.text + "\n\n" + t.text) else acc + t
        }
    }

    /** "[Приложение — …]": what became of each of the coach's changes, as the model is told before its own words. */
    private fun note(acts: List<CoachChatAct>): String = if (acts.isEmpty()) "" else acts.joinToString("; ", "[Приложение — ", "]\n") { a ->
        when (a.state) {
            CoachActState.DONE -> "сделано: ${a.text}"
            CoachActState.PENDING -> "ждёт «Принять»: ${a.text}"
            CoachActState.DECLINED -> "человек отказался: ${a.text}"
            CoachActState.UNDONE -> "было сделано, человек вернул как было: ${a.text}"
            CoachActState.REFUSED -> "не сделано: ${a.text}"
        }
    }

    private suspend fun nextId(repo: TrainingRepository): Long =
        maxOf(repo.nowMs(), (repo.store.coachChatNow().maxOfOrNull { it.id } ?: 0L) + 1)

    /**
     * Asks [question] with the summary [context] gives: the question and the answer are kept, the answer's changes
     * checked and the ones needing no «Принять» made. When there is no answer the question is taken back out (the screen
     * puts it back in the field) and the reason thrown ([forma.app.sync.CoachException]).
     */
    suspend fun ask(repo: TrainingRepository, api: CoachApi, question: String, context: suspend () -> String): CoachChatMsg {
        val q = question.trim()
        val mine = CoachChatMsg(nextId(repo), true, q)
        repo.store.editCoachChat { it + mine }
        try {
            val reply = api.askCoach(history(repo.store.coachChatNow()), context(), CoachActions.declarations)
            // «Новый разговор» while the answer was on its way: the talk it answers is gone, and so are its changes.
            if (repo.store.coachChatNow().none { it.id == mine.id }) return CoachChatMsg(nextId(repo), false, reply.text)
            // The «easier» levers made in this answer, its second go included ([easierKind]).
            val eased = mutableSetOf<String>()
            var acts = change { reply.calls.map { act(repo, it, eased) } }
            // What the app did goes first (a long answer is cut at its end on the way to the model), and words of the model
            // dressed as the app's are dropped: only the app says what was done.
            fun own(t: String) = t.lines().filterNot { it.trimStart().startsWith("[Приложение") }.joinToString("\n").trim()
            var text = own(reply.text)
            // A change the app could not make (out of its limits, the wrong day): the coach is told why and gets one more
            // go — to put the call right or to say it plainly — before the person sees «Не получилось» (Denis,
            // 23 November: «хочу чтобы она буквально любой запрос понимала»). Once: no loop.
            val refused = acts.filter { it.state == CoachActState.REFUSED }
            if (refused.isNotEmpty()) {
                val told = "[Приложение] Не сделано: " + refused.joinToString("; ") { "${it.call.name} — ${it.text}" } +
                    ". Исправь вызов по причине (другие числа, другой день, другая функция) или коротко объясни человеку. Уже сделанное не повторяй."
                val turns = history(repo.store.coachChatNow()) + CoachTurn(CoachTurn.MODEL, (note(acts) + text).trim().ifBlank { "…" }) + CoachTurn(CoachTurn.USER, told)
                val again = runCatching { api.askCoach(turns, context(), CoachActions.declarations) }.getOrNull()
                if (again != null && repo.store.coachChatNow().any { it.id == mine.id }) {
                    // A call it makes again as it was (made already, or waiting for «Принять») is not made twice.
                    fun bare(c: CoachCall) = c.name to kotlinx.serialization.json.JsonObject(c.args - "why")
                    val kept = acts.filter { it.state != CoachActState.REFUSED }.map { bare(it.call) }
                    val more = change { again.calls.filter { bare(it) !in kept }.map { act(repo, it, eased) } }
                    val second = own(again.text)
                    // What the second go put right is not shown as failed; what it left unsaid stays on the cards.
                    if (more.isNotEmpty() || second.isNotBlank()) acts = acts.filter { it.state != CoachActState.REFUSED } + more
                    if (second.isNotBlank()) text = if (acts.any { it.state != CoachActState.REFUSED } && text.isNotBlank() && more.isEmpty()) "$text\n\n$second" else second
                }
            }
            val said = (note(acts) + text).trim()
            val msg = CoachChatMsg(nextId(repo), false, text, acts, said)
            repo.store.editCoachChat { it + msg }
            return msg
        } catch (e: Exception) {
            repo.store.editCoachChat { list -> list.filter { it.id != mine.id } }
            throw e
        }
    }

    /**
     * The kind of an «easier» call of the paces or of a ladder's step (one for the paces, one for each ladder); null for
     * any other call. Easier is made at once, and each call reads the state the one before it left: a call repeated in an
     * answer — a duplicate, or sent again on the second go with "steps" added — cut the fitness twice, at once, and the
     * plan gives it back only slowly (the audit of 24 November). One of a kind in an answer; the next one waits for
     * another request.
     */
    private fun easierKind(call: CoachCall): String? {
        fun arg(key: String) = (call.args[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content?.trim()
        if (arg("change") != "easier") return null
        return when (call.name) {
            CoachActions.RUN_PACE -> call.name
            CoachActions.RUN_STEP -> "${call.name}:${arg("kind")}"
            else -> null
        }
    }

    /**
     * A call of the coach's checked: made at once, waiting for «Принять», or not possible (and why). One bad call never
     * loses the answer and the changes already made with it. [eased]: the «easier» kinds made or waiting in this answer.
     */
    private suspend fun act(repo: TrainingRepository, call: CoachCall, eased: MutableSet<String>): CoachChatAct {
        val kind = easierKind(call)
        if (kind != null && kind in eased) {
            val why = if (call.name == CoachActions.RUN_PACE) "Темпы уже стали спокойнее, второй раз за ответ не меняю." else "Эта пробежка уже стала легче, второй раз за ответ не меняю."
            return CoachChatAct(call, why, null, CoachActState.REFUSED)
        }
        val c = runCatching { CoachActions.prepare(repo, call) }.getOrElse { return CoachChatAct(call, "Не получилось разобрать изменение.", null, CoachActState.REFUSED) }
        val act = when (c) {
            is CoachActions.Refused -> CoachChatAct(call, c.why, null, CoachActState.REFUSED)
            // A button to a screen changes nothing: shown, not kept among the changes.
            is CoachActions.Ready -> if (call.name == CoachActions.OPEN) CoachChatAct(call, c.text, c.why, CoachActState.DONE)
            else if (c.mode == CoachActions.Mode.CONFIRM) CoachChatAct(call, c.text, c.why, CoachActState.PENDING)
            else runCatching { CoachActions.make(repo, c) }.getOrNull()
                ?.let { CoachChatAct(call, c.text, c.why, CoachActState.DONE, it.id) }
                ?: CoachChatAct(call, "Не получилось: ${c.text}", c.why, CoachActState.REFUSED)
        }
        if (kind != null && act.state != CoachActState.REFUSED) eased += kind
        return act
    }

    private suspend fun update(repo: TrainingRepository, msgId: Long, index: Int, f: (CoachChatAct) -> CoachChatAct) {
        repo.store.editCoachChat { list ->
            list.map { m -> if (m.id != msgId) m else m.copy(acts = m.acts.mapIndexed { i, a -> if (i == index) f(a) else a }) }
        }
    }

    private suspend fun actOf(repo: TrainingRepository, msgId: Long, index: Int): CoachChatAct? =
        repo.store.coachChatNow().firstOrNull { it.id == msgId }?.acts?.getOrNull(index)

    /**
     * «Принять»: the change checked again against the data as they are now, and made; or said why it cannot be. When it
     * now says something else than the card did (the data moved on since), it is not made: the card shows the new words
     * and waits for «Принять» again.
     */
    suspend fun accept(repo: TrainingRepository, msgId: Long, index: Int): CoachChatAct? = change {
        val act = actOf(repo, msgId, index)?.takeIf { it.state == CoachActState.PENDING } ?: return@change null
        val next = when (val c = CoachActions.prepare(repo, act.call)) {
            is CoachActions.Refused -> act.copy(text = c.why, state = CoachActState.REFUSED)
            is CoachActions.Ready ->
                if (c.text != act.text) act.copy(text = c.text)
                else act.copy(text = c.text, state = CoachActState.DONE, logId = CoachActions.make(repo, c).id)
        }
        update(repo, msgId, index) { next }
        next
    }

    /** «Не надо». */
    suspend fun decline(repo: TrainingRepository, msgId: Long, index: Int) = change {
        update(repo, msgId, index) { if (it.state == CoachActState.PENDING) it.copy(state = CoachActState.DECLINED) else it }
    }

    /** «Вернуть»: the change taken back. False when it cannot be any more (the same thing changed since). */
    suspend fun undo(repo: TrainingRepository, msgId: Long, index: Int): Boolean = change {
        val act = actOf(repo, msgId, index) ?: return@change false
        val entry = repo.store.coachLogNow().firstOrNull { it.id == act.logId } ?: return@change false
        if (!CoachActions.undo(repo, entry)) return@change false
        update(repo, msgId, index) { it.copy(state = CoachActState.UNDONE) }
        true
    }

    /** «Вернуть» from the list of changes (not from a card): the same lock as the cards'. */
    suspend fun undoEntry(repo: TrainingRepository, entry: CoachLogEntry): Boolean = change { CoachActions.undo(repo, entry) }

    /** Workout reviews being asked, by workout id: one request each, made to the end and kept whoever still watches. */
    private val reviewing = mutableMapOf<Long, kotlinx.coroutines.Deferred<String?>>()

    /**
     * The coach's review of workout [workoutId]: the kept one, or asked once ([question] with [context]) and kept. A card
     * that leaves (another screen, a rotation) does not lose it nor make it asked again.
     */
    fun review(repo: TrainingRepository, api: CoachApi, workoutId: Long, question: String, context: suspend () -> String): kotlinx.coroutines.Deferred<String?> =
        synchronized(reviewing) {
            reviewing[workoutId]?.takeIf { it.isActive } ?: scope.async {
                repo.store.coachReview(workoutId) ?: api.askCoach(listOf(CoachTurn(CoachTurn.USER, question)), context()).text.trim()
                    .takeIf { it.isNotBlank() }?.also { repo.store.setCoachReview(workoutId, it) }
            }.also { reviewing[workoutId] = it }
        }

    /** «Новый разговор»: the talk cleared (the changes made stay, with their «Вернуть» in «Что поменял тренер»). */
    suspend fun clear(repo: TrainingRepository) {
        failed.value = null
        repo.store.editCoachChat { emptyList() }
    }
}
