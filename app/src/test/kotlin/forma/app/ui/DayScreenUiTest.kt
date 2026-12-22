package forma.app.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import forma.app.data.FormaDatabase
import forma.app.data.Settings
import forma.app.data.SettingsStore
import forma.app.data.TrainingRepository
import forma.app.ui.screens.DayScreen
import forma.app.ui.screens.HistoryItemScreen
import forma.app.ui.screens.PlanScreen
import forma.app.ui.screens.TodayScreen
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
import forma.core.run.Lap
import forma.core.run.RunResult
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

/** A day of the plan in full, one tap from the week; and a saved run talked through. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xxhdpi")
class DayScreenUiTest {
    @get:Rule val compose = createComposeRule()

    private val monday = LocalDate.of(2026, 10, 12)
    private val clock = monday.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun settle() {
        repeat(6) {
            Thread.sleep(150)
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
    }

    /** Denis: the gym Tue/Thu/Sat, running Mon/Tue/Thu/Sat, a trial due. */
    private fun repo(): TrainingRepository = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = SettingsStore(ctx, "ui-day")
        store.clear()
        val repo = TrainingRepository(FormaDatabase.create(ctx, inMemory = true), store, now = { clock })
        repo.completeOnboarding(
            Profile(
                name = "Денис", aim = Aim(LiftFocus.POWERBUILDING, RunFocus.ENDURANCE, Emphasis.BALANCED), experience = Experience.ADVANCED,
                runLevel = RunLevel.BASE, trainingDays = setOf(1, 2, 4, 6), bodyWeightKg = 80.0, birthYear = 2008, doubleDays = true,
                runGoal = RunGoal(1500, 330), lapMeters = 230, gymDays = setOf(2, 4, 6), runDays = setOf(1, 2, 4, 6),
            ),
        )
        repo.store.setRunState(repo.store.runStateNow().copy(runs = 2, walkStage = -1))
        repo
    }

    @Test fun thursdayOpensFromThePlanWithWhyAndHow() {
        val repo = repo()
        // A trial asked for (or earned): no trial comes just because none was run.
        runBlocking { repo.store.setRunState(repo.store.runStateNow().copy(testSoon = true)) }
        val nav = Navigator(Screen.Plan)
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides nav, LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("carbon")) {
                    Box(Modifier.fillMaxSize().background(F.c.bg)) {
                        when (val s = nav.current) {
                            is Screen.Day -> DayScreen(LocalDate.ofEpochDay(s.epochDay))
                            else -> PlanScreen()
                        }
                    }
                }
            }
        }
        settle()
        compose.onAllNodesWithText("Чт")[0].performScrollTo().performClick()
        settle()
        assertEquals(Screen.Day(monday.plusDays(3).toEpochDay()), nav.current)
        compose.onNodeWithText("Четверг").assertExists()
        // The hard run of the day: the trial is due, and Monday is two days after Saturday's legs — so it falls on Thursday.
        compose.onAllNodesWithText("Контрольный", substring = true)[0].assertExists()
        // The run first (the hard run before the gym), then the gym: each with its own why.
        compose.onNodeWithText("Почему так").performScrollTo().performClick()
        // The run's own words come once its workout is read from the database.
        compose.waitUntil(10_000) { settle(); compose.onAllNodesWithText("Что даёт телу").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Что даёт телу").performScrollTo()
        compose.onAllNodesWithText("Что дальше")[0].performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-day.png")
        compose.onNodeWithText("Почему в этот день").performScrollTo()
        compose.onNodeWithText("Тяжёлый бег — в день верха", substring = true).performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-day-why.png")
    }

    /** The sessions that come next on the main screen open their day. */
    @Test fun aDayOnTheMainScreenOpensToo() {
        val repo = repo()
        val nav = Navigator(Screen.Today)
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides nav, LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("carbon")) {
                    Box(Modifier.fillMaxSize().background(F.c.bg)) {
                        when (val s = nav.current) {
                            is Screen.Day -> DayScreen(LocalDate.ofEpochDay(s.epochDay))
                            else -> TodayScreen()
                        }
                    }
                }
            }
        }
        settle()
        compose.waitUntil(10_000) { settle(); compose.onAllNodesWithText("Чт").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Чт").performScrollTo().performClick()
        settle()
        assertEquals(Screen.Day(monday.plusDays(3).toEpochDay()), nav.current)
        compose.onNodeWithText("Четверг").assertExists()
        compose.onNodeWithText("15 октября").assertExists()
    }

    /** Monday's hard run replaced by a free run: the day says so, as the main screen does, and the run's story is a tap away. */
    @Test fun aHardDayDoneByAFreeRunSaysSo() {
        val repo = repo()
        runBlocking { repo.saveRun(repo.freeRun(230), RunResult(1.0, 5, 1500, distanceM = 4200.0), clock, emptyList(), monday) }
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides Navigator(Screen.Plan), LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("carbon")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { DayScreen(monday) } }
            }
        }
        settle()
        compose.onNodeWithText("Сегодня").assertExists()
        compose.onNodeWithText("Сделано вместо плановой").assertExists()
        compose.onNodeWithText("перешла на следующий тяжёлый день", substring = true).assertExists()
        compose.onNodeWithText("Разбор пробежки", ignoreCase = true).assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-day-done-other.png")
    }

    /**
     * Monday's planned hard run done (tempo, the trial not due): the plan has moved on (the next hard one is race pace),
     * but Monday — on the main screen, in the day and in the week — shows what was run, not the next one as "moved".
     */
    private fun doneMonday(): TrainingRepository {
        val repo = repo()
        runBlocking {
            repo.store.setRunState(repo.store.runStateNow().copy(runs = 6, vdot = 50.0, lastTestDay = monday.toEpochDay() - 7))
            val w = repo.runFor(SessionKind.RUN_QUALITY, monday)
            // Two days after Saturday's legs: tempo, race pace on Thursday (legs fresh).
            assertEquals(forma.core.run.RunType.TEMPO, w.type)
            repo.saveRun(w, RunResult(1.0, 7, 1800, distanceM = 4000.0), clock - 1_900_000, emptyList(), monday)
            assertEquals(forma.core.run.RunType.GOAL_PACE, repo.runFor(SessionKind.RUN_QUALITY, monday.plusDays(3)).type)
        }
        return repo
    }

    private fun show(repo: TrainingRepository, screen: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides Navigator(Screen.Today), LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("carbon")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { screen() } }
            }
        }
        settle()
    }

    /** The loop GPS measured clearly shorter than set: «Сегодня» asks to set it, and setting it closes the question. */
    @Test fun theMeasuredLoopIsAskedOnTheMainScreen() {
        val repo = repo()
        runBlocking { repo.updateSettings { it.copy(loopSeen = forma.app.data.LoopSeen(205, 230)) } }
        show(repo) { TodayScreen() }
        compose.onNodeWithText("По GPS круг около 205\u00A0м").performScrollTo().assertExists()
        compose.onNodeWithText("Поставить 205\u00A0м").performScrollTo().performClick()
        compose.waitUntil(10_000) { settle(); runBlocking { repo.store.profileNow()!!.lapMeters } == 205 }
        assertEquals(205, runBlocking { repo.store.profileNow()!!.lapMeters })
        compose.onAllNodesWithText("По GPS круг", substring = true).assertCountEquals(0)
    }

    @Test fun aDoneRunShowsOnTheMainScreenAsItWasRun() {
        show(doneMonday()) { TodayScreen() }
        compose.onAllNodesWithText("Темповый", substring = true)[0].assertExists()
        compose.onAllNodesWithText("в следующий тяжёлый день", substring = true).assertCountEquals(0)
    }

    @Test fun aDoneRunShowsInItsDayAsItWasRun() {
        show(doneMonday()) { DayScreen(monday) }
        compose.onAllNodesWithText("Темповый", substring = true)[0].assertExists()
        compose.onAllNodesWithText("Темп цели ·", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("перешла на следующий тяжёлый день", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Разбор пробежки", ignoreCase = true).assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-day-done.png")
    }

    @Test fun aDoneRunShowsInTheWeekAsItWasRun() {
        show(doneMonday()) { PlanScreen() }
        // Monday as run, Thursday what comes next.
        compose.waitUntil(10_000) { settle(); compose.onAllNodesWithText("Темповый", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Темп цели", substring = true)[0].performScrollTo()
        compose.onAllNodesWithContentDescription("Сделано")[0].assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-plan-done.png")
    }

    /** Trained on a pause day anyway: the run counts in the week, so the main screen and the day show it under the pause. */
    private fun runOnAPauseDay(): TrainingRepository {
        val repo = repo()
        runBlocking {
            repo.pause(monday, monday.plusDays(2))
            repo.saveRun(repo.freeRun(230), RunResult(1.0, 5, 1500, distanceM = 4200.0), clock, emptyList(), monday)
        }
        return repo
    }

    @Test fun aRunOnAPauseDayShowsOnTheMainScreen() {
        show(runOnAPauseDay()) { TodayScreen() }
        compose.onNodeWithText("Пауза до", substring = true).assertExists()
        compose.onNodeWithText("Вне плана", substring = true, ignoreCase = true).performScrollTo()
    }

    @Test fun aRunOnAPauseDayShowsInItsDay() {
        show(runOnAPauseDay()) { DayScreen(monday) }
        compose.onNodeWithText("Пауза:", substring = true).assertExists()
        compose.onNodeWithText("Вне плана", substring = true, ignoreCase = true).performScrollTo()
    }

    /** Large font (×1.5): the day still reads — the run's parts and its reasons wrap, nothing is cut off. */
    @Test fun theDayReadsInALargeFont() {
        val repo = repo()
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(d.density, 1.5f),
                LocalRepo provides repo, LocalNav provides Navigator(Screen.Plan), LocalSettings provides Settings(),
            ) {
                FormaTheme(Looks.byId("carbon")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { DayScreen(monday.plusDays(3)) } }
            }
        }
        settle()
        compose.onNodeWithText("Четверг").assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-day-large.png")
        compose.onNodeWithText("Почему так").performScrollTo().performClick()
        compose.onNodeWithText("Что даёт телу").performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-day-large2.png")
    }

    /** Race pace on the stadium, the first reps too fast, a 9 for effort: the debrief says so and what follows. */
    @Test fun aSavedRunIsTalkedThrough() {
        val repo = repo()
        val id = runBlocking {
            val w = repo.runFor(SessionKind.RUN_QUALITY, monday.plusDays(3), trial = false)
            val lap = w.segments.first { it.lapSec != null }.lapSec!!
            val laps = (1..6).map { rep -> Lap(if (rep <= 2) lap - 3 else lap, lap - 0.5, lap + 0.5, 1, 1, rep) }
            repo.saveRun(w, RunResult(1.0, 9, 1800, distanceM = 4000.0, workPace = 220.0, laps = laps), clock, emptyList(), monday).first
        }
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides Navigator(Screen.History), LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("carbon")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { HistoryItemScreen(id) } }
            }
        }
        settle()
        compose.onNodeWithText("Разбор", ignoreCase = true).performScrollTo()
        compose.onNodeWithText("Круги отрезков: 4 из 6 в темпе", substring = true).performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-debrief.png")
        compose.onNodeWithText("9 из 10, задумано", substring = true).performScrollTo()
        compose.onNodeWithText("Восстановление").performScrollTo()
        compose.onRoot().captureRoboImage("build/shots/carbon-debrief2.png")
    }

    private fun withRace(repo: TrainingRepository, day: LocalDate) = runBlocking {
        repo.updateProfile(repo.store.profileNow()!!.let { it.copy(runGoal = it.runGoal!!.copy(date = day.toEpochDay())) })
        repo
    }

    /** The day before the goal race: the main screen says what to do with it. */
    @Test fun theDayBeforeTheRaceSaysWhatToDo() {
        show(withRace(repo(), monday.plusDays(1))) { TodayScreen() }
        compose.onNodeWithText("Забег завтра: 1,5 км за 5:30", substring = true).performScrollTo()
        compose.onNodeWithText("20 минут легко", substring = true).assertExists()
    }

    /** On the race day the race is on the main screen, with the start. */
    @Test fun onTheRaceDayTheRaceIsOnTheMainScreen() {
        show(withRace(repo(), monday)) { TodayScreen() }
        compose.onNodeWithText("Забег сегодня: 1,5 км", substring = true).performScrollTo()
        // Monday's planned hard run is the race: one start, in its card.
        compose.onNodeWithText("Начни её в карточке", substring = true).assertExists()
        compose.onAllNodesWithText("К старту").assertCountEquals(0)
        compose.onNodeWithText("Забег").assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-race-day.png")
    }

    /** Thursday, a hard run and the upper body: the day says the run first and why, the run's card before the gym's. */
    @Test fun aDoubleDaySaysWhatFirstAndWhy() {
        val repo = repo()
        // No trial due: Thursday's hard run is an ordinary one.
        runBlocking { repo.store.setRunState(repo.store.runStateNow().copy(runs = 6, vdot = 49.0, lastTestDay = monday.toEpochDay() - 3)) }
        show(repo) { DayScreen(monday.plusDays(3)) }
        // The advice is worked out from the day as it stands: it comes a moment after the plan.
        compose.waitUntil(10_000) {
            settle()
            compose.onAllNodesWithText("Сначала бег, потом зал").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage("build/shots/carbon-day-order.png")
        compose.onNodeWithText("Сначала бег, потом зал").performScrollTo()
        compose.onNodeWithText("руки и спину бег почти не утомляет", substring = true).assertExists()
        compose.onRoot().captureRoboImage("build/shots/carbon-day-order.png")
    }
}
