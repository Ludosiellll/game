package forma.app.ui

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import forma.app.data.FormaDatabase
import forma.app.data.Settings
import forma.app.data.SettingsStore
import forma.app.data.TrainingRepository
import forma.app.ui.screens.LibraryScreen
import forma.app.ui.screens.PlanScreen
import forma.app.ui.theme.F
import forma.app.ui.theme.FormaTheme
import forma.app.ui.theme.Looks
import forma.core.model.Catalog
import forma.core.model.Experience
import forma.core.model.Goal
import forma.core.model.LoadKind
import forma.core.model.Profile
import forma.core.model.RunLevel
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Changing the plan from its screen and from a session: rep range, rest, an exercise added for good. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class PlanEditsUiTest {
    @get:Rule val compose = createComposeRule()

    private fun settle() {
        repeat(6) {
            Thread.sleep(150)
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
    }

    private fun repo(name: String): TrainingRepository {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = SettingsStore(ctx, name)
        runBlocking { store.clear() }
        return TrainingRepository(FormaDatabase.create(ctx, inMemory = true), store).also {
            runBlocking {
                it.completeOnboarding(
                    Profile(name = "Денис", goal = Goal.HYBRID, experience = Experience.INTERMEDIATE, runLevel = RunLevel.BASE, trainingDays = setOf(1, 3, 5), bodyWeightKg = 80.0),
                )
            }
        }
    }

    private fun show(repo: TrainingRepository, nav: Navigator, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalRepo provides repo, LocalNav provides nav, LocalSettings provides Settings()) {
                FormaTheme(Looks.byId("carbon")) { Box(Modifier.fillMaxSize().background(F.c.bg)) { content() } }
            }
        }
        settle()
    }

    /** The gym sessions stand closed under their titles: a tap opens the exercises. */
    private fun openSession(title: String) {
        compose.onNodeWithTag("session:$title").performScrollTo().performClick()
        settle()
    }

    @Test fun repRangeAndRestAreSetOnThePlan() {
        val repo = repo("ui-plan-range")
        val t = runBlocking { repo.store.programNow()!!.templates.first() }
        val slot = t.slots.first()
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        openSession(t.title)
        compose.onAllNodesWithText(Catalog[slot.exerciseId].name)[0].performScrollTo().performClick()
        settle()
        val range = if (slot.repMin == 10 && slot.repMax == 15) "12–20" else "10–15"
        compose.onNodeWithText(range).performScrollTo().performClick()
        compose.onNodeWithText("1:30").performScrollTo().performClick()
        settle()
        compose.onAllNodesWithText("Сохранить")[0].performClick()
        settle()
        val s = runBlocking { repo.store.settingsNow() }
        assertEquals(range.split("–").map { it.toInt() }, s.reps[slot.exerciseId])
        assertEquals(if (slot.restSec == 90) null else 90, s.rest[slot.exerciseId])
        // The row shows the new numbers — once the plan is rebuilt in the background (a fixed wait was not always enough).
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithText("$range\u00A0повторов", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun theAddButtonOfADayOpensTheLibraryForThatDay() {
        val repo = repo("ui-plan-add")
        val t = runBlocking { repo.store.programNow()!!.templates.first() }
        val nav = Navigator(Screen.Plan)
        show(repo, nav) { PlanScreen() }
        openSession(t.title)
        compose.onAllNodesWithText("Добавить упражнение", ignoreCase = true)[0].performScrollTo().performClick()
        settle()
        assertEquals(Screen.Library(LibraryMode.AddToPlan(t.id)), nav.current)
    }

    @Test fun anExerciseAddedInASessionCanGoIntoThePlan() {
        val repo = repo("ui-plan-session")
        val t = runBlocking { repo.store.programNow()!!.templates.first() }
        val id = runBlocking { repo.startLift(t.id) }
        val nav = Navigator(Screen.Today)
        show(repo, nav) { LibraryScreen(LibraryMode.AddToWorkout(id)) }
        val pick = Catalog["db_curl"]
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(pick.name))
        compose.onAllNodesWithText(pick.name)[0].performClick()
        settle()
        compose.onNodeWithText("В план насовсем").performClick()
        settle()
        // The tap saves off the main thread: under load it may land a little later.
        compose.waitUntil(5_000) { runBlocking { repo.store.settingsNow().added[t.id] } != null }
        assertEquals(listOf(pick.id), runBlocking { repo.store.settingsNow().added[t.id] })
        val item = runBlocking { repo.planOf(repo.db.workouts().get(id)!!)!!.items.last() }
        assertEquals(pick.id, item.exerciseId)
        assertTrue(item.addedForGood)
    }

    /**
     * Denis, 23 November: the coach moves an exercise ("поставь первым"), and the workout follows — the plan's screen
     * must show the same order, or the change looks undone.
     */
    @Test fun theOwnOrderOfExercisesIsShownOnThePlan() {
        val repo = repo("ui-plan-order")
        val t = runBlocking { repo.store.programNow()!!.templates.first() }
        val plan = runBlocking { repo.liftPlan(t.id, java.time.LocalDate.now()) }
        val first = plan.items.first()
        val last = plan.items.last()
        runBlocking { repo.updateSettings { it.copy(order = mapOf(t.id to listOf(last.planId ?: last.exerciseId))) } }
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        openSession(t.title)
        // The names in the order the screen lays them out.
        fun shown(): List<String> {
            val out = mutableListOf<String>()
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.forEach { out += it.text }
                n.children.forEach(::walk)
            }
            walk(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
            return out
        }
        fun moved() = shown().let { it.indexOf(last.name) in 0 until it.indexOf(first.name) }
        // The plan is built in the background: the rows follow it once it is there.
        runCatching {
            compose.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                moved()
            }
        }
        assertTrue(moved(), "«${last.name}» is asked to go first, above «${first.name}»: ${shown().filter { n -> plan.items.any { it.name == n } }}")
        assertTrue(compose.onAllNodesWithText("Свой порядок упражнений", substring = true).fetchSemanticsNodes().isNotEmpty(), "the screen says the order is the person's own")
    }

    /** 23 November: one tap on «1 неделя» paused the plan and restarted the cycle. Now it asks first. */
    @Test fun aPauseIsAskedBeforeItStarts() {
        val repo = repo("ui-plan-pause")
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        compose.onNodeWithText("Пауза").performScrollTo().performClick()
        settle()
        compose.onNodeWithText(forma.core.text.Ru.weeks(1)).performClick()
        settle()
        assertEquals(null, runBlocking { repo.store.settingsNow().pauseUntil })
        compose.onNodeWithText("Поставить паузу").performClick()
        settle()
        assertTrue(runBlocking { repo.store.settingsNow().pauseUntil } != null)
    }

    /**
     * The rows give this week's reserve, the number the workout gives, and the line over the sessions takes it from the
     * first row (23 November: the plan said «оставь 2» for the squat the workout asked to stop with 3 left).
     */
    @Test fun theRowsSayThisWeeksReserve() {
        val repo = repo("ui-plan-reserve")
        val t = runBlocking { repo.store.programNow()!!.templates.first() }
        // One session done: the weights are known, so the rows say a reserve (none while a weight is being found).
        runBlocking {
            val id = repo.startLift(t.id)
            repo.planOf(repo.db.workouts().get(id)!!)!!.items.forEach { item ->
                repeat(item.prescription.sets) { repo.logSet(id, item, item.prescription.weight ?: 20.0, item.prescription.reps, 2) }
            }
            repo.finishLift(id, 7)
        }
        val plan = runBlocking { repo.liftPlan(t.id, repo.today()) }
        val item = plan.items.sortedBy { it.position }
            .first { !it.prescription.calibrate && Catalog[it.exerciseId].load != LoadKind.TIMED && it.prescription.rir > 0 }
        val reserve = item.prescription.rir
        // The cycle's first week: a rep more in reserve than the plan's own number, which the row used to say.
        assertTrue(reserve != item.slot.rir, "this week $reserve, the plan's own ${item.slot.rir}")
        show(repo, Navigator(Screen.Plan)) { PlanScreen() }
        openSession(t.title)
        fun legend() = compose.onAllNodesWithText("На этой неделе стоп, когда можешь ещё\u00A0$reserve.", substring = true).fetchSemanticsNodes().isNotEmpty()
        // The plans are built in the background.
        runCatching {
            compose.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                legend()
            }
        }
        assertTrue(legend(), "the line over the exercises says «стоп, когда можешь ещё $reserve»")
    }
}
