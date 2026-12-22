package forma.app.run

import forma.app.data.AppJson
import forma.core.run.Fix
import forma.core.run.RunTracker
import forma.core.run.RunWorkout
import forma.core.run.TimelineState
import forma.core.run.TrackerSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File

/** Snapshot of the running session for the screen and the notification. */
data class RunUi(
    val workout: RunWorkout,
    val state: RunTracker.State,
    val elapsedSec: Int,
    val timeline: TimelineState,
    val distanceM: Double,
    val pace: Double?,
    val avgPace: Double?,
    val gps: Boolean,
    val gpsAccuracy: Float?,
    val startedAt: Long,
    /** Brought back after the system closed the app mid-run: paused where it was last saved. */
    val restored: Boolean = false,
    /** The last lap pressed on a track, how many so far, and seconds into the lap being run (null off a track). */
    val lastLap: forma.core.run.Lap? = null,
    val laps: Int = 0,
    val lapClock: Int? = null,
    /** An easy or long run kept going past its plan: seconds beyond it. */
    val overSec: Int = 0,
    /** On a stadium after the warm-up: the plan waits for the start press on the line. */
    val waiting: Boolean = false,
    /** Paused by the auto-pause (standing on the road), not by hand: it goes on with running. */
    val autoPaused: Boolean = false,
    /** Steps a minute right now, from the step counter. */
    val cadence: Int? = null,
    /** The last laps pressed, oldest first (at most [RECENT_LAPS]): the times of the reps on the run screen. */
    val recentLaps: List<forma.core.run.Lap> = emptyList(),
    /** Fixes came, and none for a while: the GPS signal is gone ([RunTracker.gpsLost]); [gpsAccuracy] is null then. */
    val gpsLost: Boolean = false,
)

/** How many of the last laps the run screen reads. */
const val RECENT_LAPS = 8

/** A run on disk, enough to carry on after the process was killed. */
@Serializable
data class SavedRun(
    val tracker: TrackerSnapshot,
    val startedAtWall: Long,
    val gps: Boolean,
    val voice: Boolean = true,
    val beeps: Boolean = true,
    val vibration: Boolean = true,
    val autoPause: Boolean = true,
    /** Wall-clock time of this save: how long the app was gone when it comes back. */
    val savedAtWall: Long = 0L,
    /** The phone's step counter at this save (it counts since the phone started): the steps taken while the app was gone. */
    val stepTotal: Long? = null,
    /** Standing by the auto-pause at this save: the run itself was going. */
    val autoPaused: Boolean = false,
)

/** A run on disk the app did not see the end of: when it was last saved, the step counter then, and whether it was going. */
data class RunGap(val savedAtWall: Long, val stepTotal: Long?, val running: Boolean)

/**
 * The current run on disk: a small state file rewritten every few seconds (write to a temporary file, then rename)
 * and the GPS points appended as they come.
 */
class RunStore(dir: File) {
    private val state = File(dir, "run_current.json")
    private val tmp = File(dir, "run_current.json.tmp")
    private val track = File(dir, "run_current.csv")

    /** The stop of the run the loud notice was posted for ([RunAlerts]): kept across starts of the process. */
    private val toldFile = File(dir, "run_current.told")

    fun saveTold(stop: String) {
        runCatching { toldFile.writeText(stop) }
    }

    fun told(): String? = runCatching { if (toldFile.exists()) toldFile.readText() else null }.getOrNull()

    fun saveState(s: SavedRun) {
        tmp.writeText(AppJson.encodeToString(SavedRun.serializer(), s))
        if (!tmp.renameTo(state)) {
            state.delete()
            tmp.renameTo(state)
        }
    }

    fun appendPoints(points: List<Fix>) {
        if (points.isEmpty()) return
        track.appendText(points.joinToString("") { "${it.timeMs},${it.lat},${it.lon},${it.accuracy}\n" })
    }

    fun load(): Pair<SavedRun, List<Fix>>? {
        if (!state.exists()) return null
        val saved = runCatching { AppJson.decodeFromString(SavedRun.serializer(), state.readText()) }.getOrNull() ?: return null
        val points = if (!track.exists()) emptyList() else runCatching {
            track.readLines().mapNotNull { line ->
                // The last line may be cut short by the kill: skip what does not parse.
                runCatching {
                    val p = line.split(',')
                    Fix(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toFloat())
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
        return saved to points
    }

    fun clear() {
        state.delete()
        tmp.delete()
        track.delete()
        toldFile.delete()
    }
}

/** Process-wide holder: the service writes, the UI reads. One run at a time. */
object RunSession {
    private val _ui = MutableStateFlow<RunUi?>(null)
    val ui: StateFlow<RunUi?> = _ui.asStateFlow()

    @Volatile var tracker: RunTracker? = null
        internal set
    @Volatile var gpsEnabled: Boolean = false
        internal set
    @Volatile var startedAtWall: Long = 0L
        internal set
    internal var voice = true
    internal var beeps = true
    internal var vibration = true
    internal var autoPause = true
    /** The run stands by the auto-pause right now. */
    @Volatile internal var autoPaused = false
    internal val points = mutableListOf<Fix>()
    private var restored = false

    /** The run came back from disk after the app was closed with it going: what is needed to carry on (see [RunService]). */
    @Volatile var gap: RunGap? = null
        internal set

    /** Why the last start did not happen (the service could not start, the workout could not be read); shown on the run screen. */
    private val _startError = MutableStateFlow<String?>(null)
    val startError: StateFlow<String?> = _startError.asStateFlow()

    private var store: RunStore? = null
    private var savedPoints = 0

    /**
     * Called once per process. A run the system closed together with the app comes back paused at its last save,
     * so the runner can carry on or save it.
     */
    fun init(store: RunStore, nowMs: Long) {
        this.store = store
        if (tracker != null) return
        val (saved, pts) = store.load() ?: return
        tracker = RunTracker.restore(saved.tracker, nowMs)
        gpsEnabled = saved.gps
        startedAtWall = saved.startedAtWall
        voice = saved.voice
        beeps = saved.beeps
        vibration = saved.vibration
        autoPause = saved.autoPause
        points.clear()
        points += pts
        savedPoints = points.size
        restored = saved.tracker.state != RunTracker.State.FINISHED
        gap = if (restored) RunGap(saved.savedAtWall, saved.stepTotal, saved.tracker.state == RunTracker.State.RUNNING || saved.autoPaused) else null
        publish(nowMs)
    }

    /** A run was going when the app was closed and nothing has carried it on yet: the runner must be told. */
    fun interrupted(): Boolean = tracker != null && restored && gap?.running == true

    /** This stop of the run: its start and its last save before the app was closed (a run carried on is saved anew). */
    private fun stopKey(): String? = gap?.let { "$startedAtWall:${it.savedAtWall}" }

    /**
     * The loud notice was posted for this stop already, in this process or an earlier one: every start of the process
     * reads the run from disk as stopped again (a sync in the background, the messages check every 15 minutes).
     */
    internal fun told(): Boolean = stopKey()?.let { it == store?.told() } == true

    internal fun markTold() {
        stopKey()?.let { store?.saveTold(it) }
    }

    internal fun failStart(reason: String) {
        _startError.value = reason
    }

    fun clearStartError() {
        _startError.value = null
    }

    /** A new run: whatever was on disk is replaced. */
    internal fun begin(t: RunTracker, gps: Boolean, voice: Boolean, beeps: Boolean, vibration: Boolean, autoPause: Boolean = true) {
        store?.clear()
        tracker = t
        gpsEnabled = gps
        startedAtWall = System.currentTimeMillis()
        this.voice = voice
        this.beeps = beeps
        this.vibration = vibration
        this.autoPause = autoPause
        autoPaused = false
        points.clear()
        savedPoints = 0
        restored = false
        gap = null
        _startError.value = null
    }

    /** The run is going again in the service. */
    internal fun attached() {
        restored = false
        gap = null
    }

    /** Writes the run to disk: the state and the GPS points since the last save. */
    internal fun save(nowMs: Long) {
        val t = tracker ?: return
        val st = store ?: return
        runCatching {
            if (points.size > savedPoints) {
                st.appendPoints(points.subList(savedPoints, points.size).toList())
                savedPoints = points.size
            }
            st.saveState(
                SavedRun(
                    t.snapshot(nowMs), startedAtWall, gpsEnabled, voice, beeps, vibration, autoPause,
                    System.currentTimeMillis(), t.stepTotal, autoPaused && t.state == RunTracker.State.PAUSED,
                ),
            )
        }
    }

    internal fun publish(nowMs: Long) {
        val t = tracker ?: return
        _ui.value = RunUi(
            t.workout, t.state, t.activeSec(nowMs), t.timeline(nowMs), t.shownDistanceM(), t.currentPace(nowMs), t.averagePace(nowMs),
            gpsEnabled, t.accuracyNow(nowMs), startedAtWall, restored, t.laps.lastOrNull(), t.laps.size,
            if (t.workout.lapMeters != null) t.lapClockSec(nowMs) else null,
            if (t.workout.isOpenEnded) 0 else ((t.timelineMs(nowMs) / 1000).toInt() - t.workout.totalSeconds).coerceAtLeast(0),
            t.waiting(nowMs),
            autoPaused && t.state == RunTracker.State.PAUSED,
            t.cadence(),
            t.laps.takeLast(RECENT_LAPS),
            gpsLost = t.gpsLost(nowMs),
        )
    }

    /**
     * A run stopped by mistake, taken back from its finish screen before it is saved: paused where it stopped
     * ([RunTracker.reopen]), written to disk at once; [RunService.ACTION_REOPEN] brings it to the foreground again.
     * False when there is no finished run to take back (saved or thrown away meanwhile).
     */
    fun reopen(nowMs: Long): Boolean {
        val t = tracker ?: return false
        if (!t.reopenable(nowMs)) return false
        t.reopen(nowMs)
        // A pause by hand: steps alone do not set the clock going again, the runner does.
        autoPaused = false
        publish(nowMs)
        save(nowMs)
        return true
    }

    /** The run was saved or thrown away. */
    fun clear() {
        tracker = null
        points.clear()
        savedPoints = 0
        restored = false
        gap = null
        store?.clear()
        _ui.value = null
    }
}
