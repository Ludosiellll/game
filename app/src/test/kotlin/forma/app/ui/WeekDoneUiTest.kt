package forma.app.ui

import forma.core.run.RunResult
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasAnyAncestor
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import forma.app.data.Feel
import forma.app.data.FormaDatabase
import forma.app.data.Settings
import forma.app.data.SettingsStore
import forma.app.data.TrainingRepository
import forma.app.ui.screens.DayScreen
import forma.app.ui.screens.HistoryScreen
import forma.app.ui.screens.NextToday
import forma.app.ui.screens.PlanScreen
import forma.app.ui.screens.ProgressScreen
import forma.app.ui.screens.TodayScreen
import forma.app.ui.screens.moodWords
import forma.app.ui.theme.F
import forma.app.ui.theme.FormaTheme
import forma.app.ui.theme.Looks
import forma.core.model.Aim
import forma.core.model.Emphasis
import forma.core.model.Experience
import forma.core.model.LiftFocus
import forma.core.model.Profile
import forma.core.model.RunFocus
import forma.core.model.RunGoal
import forma.core.model.RunLevel
import forma.core.plan.SessionKind
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Denis's week on the main screen and its days: the day's feeling kept, done sessions as done, missed and caught up. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xxhdpi")
class WeekDoneUiTest {
    @get:Rule val compose = createComposeRule()

    private val monday = LocalDate.of(2026, 10, 12)
    private var clock = monday.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun at(day: LocalDate, hour: Int = 9) {
        clock = day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun settle() {
        repeat(6) {
            Thread.sleep(150)
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
    }

    /** Denis: the gym Tue/Thu/Sat, running Mon/Thu/Sat on a 230 m track, 1500 m in 5:30 as the goal. */
    private fun repo(): TrainingRepository = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = SettingsStore(ctx, "ui-week-done")
        store.clear()
        val repo = TrainingRepository(FormaDatabase.create(ctx, inMemory = true), store, now = { clock })
        repo.completeOnboarding(
            Profile(
                name = "Денис", aim = Aim(LiftFocus.POWERBUILDING, RunFocus.ENDURANCE, Emphasis.BALANCED), experience = Experience.ADVANCED,
                runLevel = RunLevel.BASE, trainingDays = setOf(1, 2, 4, 6), bodyWeightKg = 80.0, birthYear = 2008, doubleDays = true,
                runGoal = RunGoal(1500, 330), lapMeters = 230, gymDays = setOf(2, 4, 6), runDays = setOf(1, 4, 6),
            ),
        )
        repo.store.setRunState(repo.store.runStateNow().copy(runs = 2, walkStage = -1))
        repo
    }

    private suspend fun lift(repo: TrainingRepository, templateId: String, day: LocalDate): Long {
        at(day, 18)
        val id = repo.startLift(templateId, day)
        repo.planOf(repo.db.workouts().get(id)!!)!!.items.forEach { clock += 60_000; repo.logSet(id, it, it.prescription.weight ?: 20.0, it.prescription.reps, 2) }
        repo.finishLift(id, 7)
        return id
    }

    private var shown: androidx.compose.runtime.MutableState<(@androidx.compose.runtime.Composable () -> Unit)?>? = null

    /** The content is set once per test; later screens replace the one shown. */
    private fun show(repo: TrainingRepository, nav: Navigator = Navigator(Screen.Today), screen: @androidx.compose.runtime.Composable () -> Unit) {
        val s = shown
        if (s != null) {
            s.value = null
            settle()
            s.value = screen
        } else {
            val state = androidx.compose.runtime.mutableStateOf<(@androidx.compose.runtime.Composable () -> Unit)?>(screen)
            shown = state
            compose.setContent {
                CompositionLocalProvider(LocalRepo provides repo, LocalNav provides nav, LocalSettings provides Settings()) {
                    FormaTheme(Looks.byId("carbon")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { state.value?.invoke() } }
                }
            }
        }
        settle()
    }

    /** "Так себе" is kept for the day: the second session of a double day starts light too. */
    @Test fun soSoIsKeptForTheDaysSecondSession() {
        val repo = repo()
        val thursday = monday.plusDays(3)
        val p = runBlocking { repo.store.programNow()!! }
        val run = p.week.on(4).first { it.isRun }
        at(thursday)
        show(repo) { TodayScreen() }
        compose.onNodeWithText("Так себе").performScrollTo().performClick()
        settle()
        assertEquals(Feel.LOW, runBlocking { repo.store.settingsNow().feelOn(thursday) })
        // The gym done first; after it the run is offered lighter.
        runBlocking { lift(repo, p.week.on(4).first { it.kind == SessionKind.LIFT }.templateId!!, thursday) }
        val light = runBlocking { repo.runFor(run.kind, thursday, light = true).title }
        show(repo) { Column { NextToday {} } }
        // The next session is worked out after the screen appears; under load it can take a few frames more.
        compose.waitUntil(10_000) { settle(); compose.onAllNodesWithText("Дальше: $light").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun sickOffersAPauseOfThreeDays() {
        val repo = repo()
        show(repo) { TodayScreen() }
        compose.onNodeWithText("Болею").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("Поставить паузу до 14 октября").performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-today-sick.png")
        compose.onNodeWithText("Поставить паузу до 14 октября").performClick()
        settle()
        compose.onNodeWithText("Пауза до 14 октября").assertExists()
        // The days of the pause hold no sessions.
        show(repo) { DayScreen(monday.plusDays(1)) }
        compose.onNodeWithText("Пауза", substring = true).assertExists()
        compose.onAllNodesWithText("Начать", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Зачем").assertCountEquals(0)
    }

    /** Tuesday's gym skipped, done on Wednesday: Wednesday says so, Tuesday shows "сделано в ср", Monday's run missed. */
    @Test fun aMissedLiftCaughtUpShowsOnBothDays() {
        val repo = repo()
        val p = runBlocking { repo.store.programNow()!! }
        val tue = p.week.on(2).first { it.kind == SessionKind.LIFT }
        val title = p.templates.first { it.id == tue.templateId }.title
        runBlocking { lift(repo, tue.templateId!!, monday.plusDays(2)) }
        at(monday.plusDays(2), 19)
        show(repo) { TodayScreen() }
        compose.onNodeWithText("Вместо пропущенной во вт", substring = true, ignoreCase = true).assertExists()
        compose.onNodeWithText("Разбор тренировки", ignoreCase = true).performScrollTo()
        // Not a rest day: the day trained on shows as done, no rest card.
        compose.onAllNodesWithText("Сегодня отдых").assertCountEquals(0)
        compose.onRoot().captureRoboImage("build/shots/carbon-today-caught-up.png")

        show(repo) { DayScreen(monday.plusDays(1)) }
        compose.onNodeWithText("Сделано в ср: $title").assertExists()
        show(repo) { DayScreen(monday) }
        compose.onNodeWithText("Пропущено", ignoreCase = true).assertExists()
        compose.onAllNodesWithText("Как бежать").assertCountEquals(0)
        compose.onRoot().captureRoboImage("build/shots/carbon-day-missed.png")

        // «План» says the same of the days gone by: no lap to keep on a day that is over, and nothing of the days ahead.
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        compose.waitUntil(10_000) { settle(); compose.onAllNodesWithText("пропущено").fetchSemanticsNodes().size == 1 }
        compose.onAllNodesWithText("сделано в ср").assertCountEquals(1)
        // Wednesday itself: the session, ticked.
        compose.onAllNodesWithContentDescription("Сделано").assertCountEquals(1)
    }

    /**
     * «План» draws the week as it stands (22 December): what was done has a tick, on a pause day too, what was missed is
     * said in a word, and an easy run says its minutes.
     */
    @Test fun theWeekShowsWhatWasDoneOnAPauseDayAndTheMinutesOfAnEasyRun() {
        val repo = repo()
        val easy = runBlocking {
            // Wednesday to Friday off, run on Thursday all the same: a free run of 26 minutes.
            repo.pause(monday.plusDays(2), monday.plusDays(4))
            at(monday.plusDays(3), 18)
            repo.saveRun(repo.freeRun(230), RunResult(1.0, 5, 1560, distanceM = 4200.0), clock, emptyList(), monday.plusDays(3))
            repo.runFor(SessionKind.RUN_EASY, monday.plusDays(5))
        }
        at(monday.plusDays(4))
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        fun inDay(day: LocalDate, text: String) = compose.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag("day:$day")), useUnmergedTree = true).fetchSemanticsNodes().size
        compose.waitUntil(10_000) { settle(); inDay(monday, "пропущено") == 1 }
        assertEquals(1, inDay(monday.plusDays(1), "пропущено"), "Tuesday's gym was missed too")
        assertEquals(1, inDay(monday.plusDays(2), "Пауза"))
        assertEquals(1, inDay(monday.plusDays(3), "Свободный бег"))
        assertEquals(0, inDay(monday.plusDays(3), "Пауза"), "the run stands in the place of the word")
        assertEquals(1, compose.onAllNodesWithContentDescription("Сделано").fetchSemanticsNodes().size)
        assertEquals(1, inDay(monday.plusDays(5), "${easy.totalSeconds / 60}\u00A0мин"), "Saturday's easy run by its minutes")
        assertEquals(1, inDay(monday.plusDays(6), "Отдых"))
    }

    /** A done gym session shows what was done (its sets), with the breakdown a tap away — not the next session's weights. */
    @Test fun aDoneLiftShowsWhatWasDone() {
        val repo = repo()
        val tuesday = monday.plusDays(1)
        val p = runBlocking { repo.store.programNow()!! }
        val tue = p.week.on(2).first { it.kind == SessionKind.LIFT }
        val id = runBlocking { lift(repo, tue.templateId!!, tuesday) }
        val first = runBlocking { repo.planOf(repo.db.workouts().get(id)!!)!!.items.first() }
        show(repo) { TodayScreen() }
        compose.onNodeWithText(first.name).performScrollTo()
        compose.onNodeWithText("Разбор тренировки", ignoreCase = true).performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-today-lift-done.png")
        show(repo) { DayScreen(tuesday) }
        compose.onNodeWithText("Разбор тренировки", ignoreCase = true).performScrollTo()
    }

    @Test fun historyFiltersAndSaysNoBareLoad() {
        val repo = repo()
        val p = runBlocking { repo.store.programNow()!! }
        runBlocking { lift(repo, p.week.on(2).first { it.kind == SessionKind.LIFT }.templateId!!, monday.plusDays(1)) }
        show(repo, Navigator(Screen.History)) { HistoryScreen() }
        compose.onNodeWithText("нагрузка", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Контрольные").performClick()
        settle()
        compose.onNodeWithText("Контрольных забегов ещё не было.").assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-history-filter.png")
    }

    @Test fun theLoadMetricIsTrainedness() {
        val repo = repo()
        val p = runBlocking { repo.store.programNow()!! }
        runBlocking { lift(repo, p.week.on(2).first { it.kind == SessionKind.LIFT }.templateId!!, monday.plusDays(1)) }
        show(repo, Navigator(Screen.Progress)) { ProgressScreen(initialTab = 2) }
        // The section comes into view with its details shut; they open on «Подробнее о нагрузке».
        compose.onNodeWithText("Подробнее о нагрузке").performScrollTo().performClick()
        settle()
        compose.onAllNodesWithText("Тренированность")[0].assertExists()
        compose.onAllNodesWithText("Форма").assertCountEquals(0)
    }

    /**
     * A rest day says so once, and training off the plan is offered once, in the row under the day (23 November: «Отдых»
     * over «Сегодня день восстановления», «Пробежка» «Силовая» in the card and «Свободный бег» «Другая силовая» under it).
     */
    @Test fun aRestDaySaysItOnce() {
        val repo = repo()
        at(monday.plusDays(2))
        show(repo) { TodayScreen() }
        compose.onNodeWithText("Сегодня отдых").assertExists()
        compose.onAllNodesWithText("Пробежка", ignoreCase = true).assertCountEquals(0)
        compose.onAllNodesWithText("Свободный бег", ignoreCase = true).assertCountEquals(1)
        // No gym session today: nothing for «другая» to be other than.
        compose.onAllNodesWithText("Силовая", ignoreCase = true).assertCountEquals(1)
        compose.onAllNodesWithText("Другая силовая", ignoreCase = true).assertCountEquals(0)
    }

    /** «Другая силовая» only beside a gym session of the day: Monday holds a run only, Tuesday the gym. */
    @Test fun anotherGymSessionOnlyBesideOne() {
        val repo = repo()
        at(monday)
        show(repo) { TodayScreen() }
        compose.onAllNodesWithText("Другая силовая", ignoreCase = true).assertCountEquals(0)
        compose.onAllNodesWithText("Силовая", ignoreCase = true).assertCountEquals(1)
        at(monday.plusDays(1))
        show(repo) { TodayScreen() }
        compose.onAllNodesWithText("Другая силовая", ignoreCase = true).assertCountEquals(1)
    }

    /**
     * Минимализм: the line about the day under the rule gives way once the day's feeling is said, and comes back with it
     * unset (23 November: «Силы есть, можно в полную» stood over «Сегодня полегче» and «Сегодня выздоравливаем»).
     */
    @Test fun theDaysLineGivesWayToTheFeeling() {
        val repo = repo()
        at(monday.plusDays(1))
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides Navigator(Screen.Today), LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("minimal")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { TodayScreen() } }
            }
        }
        settle()
        // No sessions yet: the first weeks' line.
        val line = moodWords(null)
        compose.onNodeWithText(line).assertExists()
        compose.onNodeWithText("Так себе").performScrollTo().performClick()
        settle()
        compose.onAllNodesWithText(line).assertCountEquals(0)
        compose.onNodeWithText("Болею").performScrollTo().performClick()
        settle()
        compose.onAllNodesWithText(line).assertCountEquals(0)
        compose.onNodeWithText("Болею").performScrollTo().performClick()
        settle()
        compose.onNodeWithText(line).assertExists()
    }

    /** «Почему так» on the plan: one line, the notes a tap away (23 November: eleven lines between the week and the gym). */
    @Test fun thePlansWhyIsATapAway() {
        val repo = repo()
        val why = forma.core.plan.Scheduler.shown(runBlocking { repo.store.programNow()!! }.week.notes)
        assertTrue(why.isNotEmpty(), "Denis's week has notes")
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        compose.onAllNodesWithText(why.first()).assertCountEquals(0)
        compose.onNodeWithText("Почему неделя такая").performScrollTo().performClick()
        settle()
        compose.onNodeWithText(why.first()).assertExists()
    }
}
