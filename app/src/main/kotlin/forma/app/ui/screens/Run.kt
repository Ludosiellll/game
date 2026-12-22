package forma.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import forma.app.data.AppJson
import forma.app.data.RunSummary
import forma.app.data.TrackPointEntity
import forma.app.run.CoachText
import forma.app.run.RunService
import forma.app.run.RunSession
import forma.app.ui.LocalNav
import forma.app.ui.LocalRepo
import forma.app.ui.LocalSettings
import forma.app.ui.Screen
import forma.app.ui.Texts
import forma.app.ui.components.FitTitle
import forma.app.ui.components.Banner
import forma.app.ui.components.Chip
import forma.app.ui.components.FCard
import forma.app.ui.components.GhostButton
import forma.app.ui.components.Hairline
import forma.app.ui.components.PrimaryButton
import forma.app.ui.components.RoundIcon
import forma.app.ui.components.Section
import forma.app.ui.components.SectionLabel
import forma.app.ui.components.StatTile
import forma.app.ui.components.Stepper
import forma.app.ui.components.TopBar
import forma.app.ui.components.runLine
import forma.app.ui.components.NumText
import forma.app.ui.theme.F
import forma.app.ui.theme.Ic
import forma.app.ui.theme.T
import forma.app.ui.theme.titleText
import forma.app.ui.theme.labelText
import forma.core.plan.SessionKind
import forma.core.run.Lap
import forma.core.run.RunTracker
import forma.core.run.RunType
import forma.core.run.RunWorkout
import forma.core.run.SegmentKind
import forma.core.run.Track
import forma.core.text.Ru
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Before the start. A run the plan put on the stadium can be run on the road this time: no laps, the distance and pace
 * by GPS, auto-pause on easy and free runs. [minutes]: the length the coach gave today's easy run, kept on the road too.
 */
@Composable
fun RunSetupScreen(workout: RunWorkout, kind: SessionKind?, minutes: Int? = null) {
    val repo = LocalRepo.current
    val today = forma.app.ui.rememberToday(repo)
    var road by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val roadRun by androidx.compose.runtime.produceState<RunWorkout?>(null, road) {
        value = when {
            !road -> null
            // The coach's own run is kept as it is run on the road: on a stadium its reps are laps.
            workout.custom -> repo.store.settingsNow().coachRun?.workout ?: workout
            kind == null -> repo.freeRun(null)
            // The same run off the stadium: an easy run for a missed hard one stays one (saved, it closes that day, not
            // the week's next easy run), and the coach's easy run keeps the coach's minutes.
            else -> repo.runFor(kind, today, light = workout.light, road = true, minutes = minutes).copy(instead = workout.instead)
        }
    }
    val lap = workout.lapMeters
    RunSetupBody(
        if (road) roadRun ?: workout else workout,
        ready = !road || roadRun != null,
        where = lap?.let {
            {
                forma.app.ui.components.Segmented(listOf("Стадион · $it м", "Улица"), if (road) 1 else 0, { i -> road = i == 1 })
            }
        },
    )
}

@Composable
private fun RunSetupBody(workout: RunWorkout, ready: Boolean, where: (@Composable () -> Unit)?) {
    val nav = LocalNav.current
    val repo = LocalRepo.current
    val settings = LocalSettings.current
    val context = LocalContext.current
    // A gym session still open (the gym, then the stadium the same day): the run's time must not end up inside it.
    val open by remember { repo.db.workouts().observeActive() }.collectAsState(initial = null)
    val openLift = open?.takeIf { it.kind == forma.app.data.Kind.LIFT }
    var askLift by remember { mutableStateOf(false) }
    // What will not work without a permission refused, said before the start (the run starts all the same).
    var denied by remember { mutableStateOf<String?>(null) }
    // On a stadium GPS counts the laps and the start: on whatever the road default is (it can still be turned off here).
    var gps by remember { mutableStateOf(settings.gps || workout.lapMeters != null) }
    var voice by remember { mutableStateOf(settings.voice) }
    // A free run may have the runner's own target: a lap time on a stadium, a pace on the road.
    var targetText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val target = if (workout.isOpenEnded) freeTarget(targetText, workout.lapMeters) else null
    val targetBad = workout.isOpenEnded && targetText.isNotBlank() && target == null
    val chosen = if (target != null) workout.copy(targetPace = target) else workout
    fun launchRun() {
        // One run at a time: an unfinished or unsaved one is shown instead of starting another over it.
        val current = RunSession.tracker
        if (current != null) {
            nav.replaceTop(if (current.state == RunTracker.State.FINISHED) Screen.RunDone(0) else Screen.RunActive)
            return
        }
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (gps && !fine && granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            android.widget.Toast.makeText(context, "Геопозиция примерная, дистанцию не посчитать. Нужна точная.", android.widget.Toast.LENGTH_LONG).show()
        }
        val stride = forma.core.run.Stride.fit(settings.strideSamples.mapNotNull { if (it.size == 2) it[0] to it[1] else null })
        RunService.start(context, chosen, gps && fine, voice, settings.beeps, settings.vibration, settings.trackLine, settings.autoPause, stride, settings.trackLoop)
        nav.replaceTop(Screen.RunActive)
    }
    // The phone's location is off while GPS is wanted and allowed: the system is asked to turn it on — Google's one-tap
    // dialog; where there is no Google Play, the settings page is offered. The run starts after the answer, whatever it is.
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { launchRun() }
    var locationOff by remember { mutableStateOf(false) }
    fun start() {
        val lm = context.getSystemService(android.location.LocationManager::class.java)
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!gps || !fine || RunSession.tracker != null || lm == null || androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)) {
            launchRun()
            return
        }
        val request = com.google.android.gms.location.LocationSettingsRequest.Builder()
            .addLocationRequest(com.google.android.gms.location.LocationRequest.Builder(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, 1000L).build())
            .setAlwaysShow(true).build()
        runCatching {
            com.google.android.gms.location.LocationServices.getSettingsClient(context).checkLocationSettings(request)
                .addOnSuccessListener { launchRun() }
                .addOnFailureListener { e ->
                    val r = (e as? com.google.android.gms.common.api.ResolvableApiException)?.resolution
                    if (r != null) turnOn.launch(androidx.activity.result.IntentSenderRequest.Builder(r).build()) else locationOff = true
                }
        }.onFailure { locationOff = true }
    }
    if (locationOff) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { locationOff = false },
            title = { Text("Геолокация выключена") },
            text = { Text("Без неё не будет дистанции. Включи её в настройках и снова нажми «Старт».") },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    locationOff = false
                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }) { Text("Открыть настройки", color = F.c.accent) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ locationOff = false; launchRun() }) { Text("Начать без GPS") } },
            containerColor = F.c.surface, titleContentColor = F.c.text, textContentColor = F.c.text2,
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val warn = deniedWarning(
            gps, granted(Manifest.permission.ACCESS_FINE_LOCATION),
            Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS),
        )
        if (warn != null && RunSession.tracker == null) denied = warn else start()
    }
    fun go() {
        val need = buildList {
            // Android 12+ ignores a request for precise location that does not ask for approximate too.
            if (gps && RunSession.tracker == null) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            // The step counter: cadence, and the distance where GPS is lost.
            if (Build.VERSION.SDK_INT >= 29 && RunSession.tracker == null) add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        val missing = need.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty() || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            missing.all { it == Manifest.permission.ACCESS_COARSE_LOCATION }
        ) start() else launcher.launch(need.toTypedArray())
    }
    if (askLift && openLift != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askLift = false },
            title = { Text("Силовая ещё открыта. Закончить её сейчас?") },
            text = { Text("Иначе время пробежки посчитается в силовую.") },
            confirmButton = {
                androidx.compose.material3.TextButton({ askLift = false; finishOnOpen = openLift.id; nav.push(Screen.Workout(openLift.id)) }) { Text("Закончить", color = F.c.accent) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ askLift = false; go() }) { Text("Позже") } },
            containerColor = F.c.surface, titleContentColor = F.c.text, textContentColor = F.c.text2,
        )
    }
    denied?.let { warn ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { denied = null },
            title = { Text("Не всё будет работать") },
            text = { Text(warn) },
            confirmButton = { androidx.compose.material3.TextButton({ denied = null; start() }) { Text("Начать", color = F.c.accent) } },
            dismissButton = { androidx.compose.material3.TextButton({ denied = null; openAppSettings(context) }) { Text("Настройки") } },
            containerColor = F.c.surface, titleContentColor = F.c.text, textContentColor = F.c.text2,
        )
    }
    // Asked again each time the screen comes back (from the system's settings): the banner goes once it is done.
    var batteryFree by remember { mutableStateOf(batteryUnrestricted(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        batteryFree = batteryUnrestricted(context)
        onPauseOrDispose {}
    }
    // No Russian voice in the phone: said here, not discovered on the track by the silence.
    var speaks by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(voice) { if (voice) forma.app.run.VoiceCoach.checkRussian(context) { speaks = it } }
    val line = runLine()
    ScrollScreen(
        bottomInset = true,
        footer = {
            PrimaryButton("Старт", {
                if (!ready || targetBad) return@PrimaryButton
                if (openLift != null && RunSession.tracker == null) askLift = true else go()
            }, Modifier.fillMaxWidth(), color = line.fill, textColor = line.ink, height = 64.dp)
        },
    ) {
        TopBar(if (workout.isOpenEnded) "Свободный бег" else runName(workout), onBack = { nav.back() }) {
            if (!workout.isOpenEnded) Text("${workout.totalSeconds / 60}\u00A0мин", style = T.secondary(15.sp))
        }
        ScreenHint(Hints.RUN, Hints.RUN_TEXT)
        where?.invoke()
        if (voice && speaks == false) {
            Banner("В телефоне нет русского голоса, будут только писки. Нажми и скачай русский язык в настройках синтеза речи.", F.c.warn) {
                val open = listOf(android.content.Intent("com.android.settings.TTS_SETTINGS"), android.content.Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                open.firstOrNull { runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
            }
        }
        // The run as the line it will be, or, of one stretch, its limit in words; the plan's note a tap away.
        if (!workout.isOpenEnded) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // «28 мин + 6 ускорений»: the minutes are at the top, what they hold besides is not.
            workout.title.substringAfter(" · ", "").takeIf { '+' in it }?.let { Text(it, style = T.body(17.sp, FontWeight.SemiBold)) }
            if (workout.segments.size > 1) Stops(runStops(workout), line.fill, F.c.bg, F.c.text)
            else forma.app.ui.RunHow.short(workout).takeIf { it.isNotEmpty() }?.let { Text(it, style = T.body(17.sp, FontWeight.SemiBold)) }
            Text(forma.app.ui.RunHow.effort(workout), style = T.secondary(15.sp))
        }
        if (workout.note.isNotEmpty()) {
            forma.app.ui.components.Fold("Как бежать") { Text(workout.note, style = T.body(15.sp)) }
        }
        if (workout.isOpenEnded) {
            Text(
                if (workout.lapMeters != null) "Секундомер и круги. Время каждого круга скажу голосом."
                else "Секундомер, дистанция и темп по GPS. Время каждого километра скажу голосом.",
                style = T.secondary(15.sp),
            )
            val lapM = workout.lapMeters
            NumberField(
                targetText, { targetText = it },
                if (lapM != null) "Цель круга (необязательно)" else "Цель темпа (необязательно)",
                if (lapM != null) "с" else "мин/км",
                keyboard = if (lapM != null) KeyboardType.Decimal else KeyboardType.Text,
                placeholder = if (lapM != null) "75" else "5:30",
            )
            Text(
                when {
                    targetBad -> if (lapM != null) "Не похоже на время круга. Впиши секунды, например 75." else "Не похоже на темп. Впиши минуты и секунды на км, например 5:30."
                    lapM != null -> "С целью после каждого круга скажу, быстро или медленно."
                    else -> "С целью скажу, если уйдёшь из темпа."
                },
                style = T.secondary(13.sp).copy(color = if (targetBad) F.c.warn else F.c.text2),
            )
        }
        // Laps and starts are the presses (GPS gives the distance, the pace and the loop's length): the GPS row says so. No
        // box for it: the loop is on the tab above, the lap button and the headset in the hint, the run screen and «Как
        // бежать ›» (23 November: «Жми «Круг»» five times before the start).
        val track = workout.lapMeters != null
        FCard(gap = 4.dp) {
            ToggleRow(
                "GPS: дистанция и темп",
                if (track) "Круги по нажатию «Круг», GPS меряет темп и длину круга" else "На беговой дорожке выключи", gps,
            ) { gps = it }
            Hairline()
            ToggleRow("Голосовые подсказки", if (track) "Начало отрезков, время каждого круга, финиш" else "Начало отрезков, километры, финиш", voice) { voice = it }
        }
        // On Xiaomi the autostart is apart from the battery: without it the system does not bring a closed run back.
        var autostartHidden by remember { mutableStateOf(autostartDone(context)) }
        if (!batteryFree) BatteryCard()
        else if (xiaomi() && !autostartHidden) AutostartRow { autostartHidden = true; hideAutostart(context) }
        // Run with a watch and no phone: the numbers go in by hand and the plan moves as after a timed run.
        GhostButton("Внести пробежку без телефона", { if (ready) nav.push(Screen.RunManual(workout)) }, Modifier.fillMaxWidth())
    }
}

/**
 * What will not work with a permission refused, in a sentence or two; null when nothing is missing. [gpsWanted]: GPS was
 * left on for this run.
 */
internal fun deniedWarning(gpsWanted: Boolean, location: Boolean, notifications: Boolean): String? {
    val parts = buildList {
        if (gpsWanted && !location) add("Без доступа к геопозиции не будет дистанции и темпа по GPS.")
        if (!notifications) add("Без уведомлений не будет таймера и кнопки «Круг» на экране блокировки.")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
}

private fun openAppSettings(context: android.content.Context) {
    runCatching {
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** The phone leaves the app out of its battery saving: the run's timer is not put to sleep with the screen off. */
internal fun batteryUnrestricted(context: android.content.Context): Boolean =
    context.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

private val XIAOMI = setOf("xiaomi", "redmi", "poco")

/** A Xiaomi, Redmi or POCO phone (MIUI, HyperOS). */
private fun xiaomi() = Build.MANUFACTURER.lowercase() in XIAOMI || Build.BRAND.lowercase() in XIAOMI

/** The first of [intents] the phone opens, else the app's settings page. */
private fun openFirst(context: android.content.Context, vararg intents: android.content.Intent) {
    val all = intents.toList() + android.content.Intent(
        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null),
    )
    all.firstOrNull { runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}

private fun autostartIntent() = android.content.Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")

/**
 * The loop as run, measured by GPS, when it is far from the lap set (5 m and 4 % at least): the lap set decides every
 * lap's target and the distance by laps, so it is said, and put right with a tap. The stadium is measured on lane 1,
 * 30 cm from the kerb; a lap of another lane, or a guess, is off by metres.
 */
@Composable
internal fun LapLengthCard(set: Int?, measured: Int?) {
    if (set == null || measured == null || abs(measured - set) < maxOf(5.0, set * 0.04)) return
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val profile by repo.store.profile.collectAsState(initial = null)
    val done = profile?.lapMeters == measured
    val pct = (abs(set - measured) * 100.0 / measured).roundToInt()
    FCard(gap = 8.dp, outline = if (done) null else F.c.accent) {
        SectionLabel("Длина круга", color = if (done) F.c.good else F.c.accent)
        if (done) {
            Text("Круг $measured\u00A0м.", style = T.body(15.sp))
        } else {
            Text(
                "По GPS твой круг ≈ $measured\u00A0м, а в настройках $set\u00A0м. Поэтому цели круга на $pct\u00A0% " +
                    "${if (set > measured) "медленнее" else "быстрее"} нужного, а дистанция ${if (set > measured) "завышена" else "занижена"}.",
                style = T.body(15.sp),
            )
            Text("Если бегаешь всегда там же, поставь новую длину.", style = T.secondary(13.sp))
            PrimaryButton("Поставить $measured\u00A0м", { scope.launch { repo.setLapMeters(measured) } }, Modifier.fillMaxWidth())
        }
    }
}

/** The runner said autostart is on (the phone does not tell): the reminder is hidden on this phone for good. */
private fun autostartDone(context: android.content.Context) =
    context.getSharedPreferences(RUN_PREFS, android.content.Context.MODE_PRIVATE).getBoolean("autostartDone", false)

private fun hideAutostart(context: android.content.Context) {
    context.getSharedPreferences(RUN_PREFS, android.content.Context.MODE_PRIVATE).edit().putBoolean("autostartDone", true).apply()
}

private const val RUN_PREFS = "forma_run"

/**
 * Battery saving still on for the app: the system's own request to switch it off, and on Xiaomi (MIUI, HyperOS) the
 * autostart list, which kills a run with the screen off just as surely. Each falls back to the app's settings page.
 */
@android.annotation.SuppressLint("BatteryLife")
@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    fun open(vararg intents: android.content.Intent) = openFirst(context, *intents)
    val xiaomi = xiaomi()
    FCard(gap = 8.dp) {
        Text(
            "Телефон может остановить таймер, когда экран погаснет. Разреши Splity работать в фоне" +
                (if (xiaomi) " и включи автозапуск." else "."),
            style = T.body(15.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Разрешить", {
                // The Google Play build may not ask for the exemption itself: the list of apps, where the app is switched.
                if (forma.app.BuildConfig.SELF_UPDATE) open(
                    android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ("package:" + context.packageName).toUri()),
                    android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                ) else open(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }, Modifier.weight(1f))
            // Only where the phone has such a list: elsewhere this led to the app's page in the settings, with nothing to do there.
            if (xiaomi) GhostButton("Включить автозапуск", { open(autostartIntent()) }, Modifier.weight(1f))
        }
    }
}

/**
 * Xiaomi with the battery saving off already: the autostart is a list of its own, and it is what lets the system bring a
 * run back after it closed the app. A line and two small buttons; "already on" hides it.
 */
@Composable
private fun AutostartRow(onDone: () -> Unit) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Включи для Splity автозапуск: без него Xiaomi не вернёт пробежку, если закроет приложение.", style = T.secondary(13.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Включить", { openFirst(context, autostartIntent()) }, Modifier.weight(1f))
            GhostButton("Уже включён", onDone, Modifier.weight(1f), color = F.c.text2)
        }
    }
}

/**
 * A free run's own target from what was typed: seconds a lap on a stadium ("75"), minutes and seconds a km on the road
 * ("5:30"); a second a lap or five seconds a km either way. Null when empty or not a pace anyone runs.
 */
internal fun freeTarget(text: String, lapM: Int?): forma.core.run.PaceRange? {
    if (text.isBlank()) return null
    val perKm = if (lapM != null) parseNum(text)?.takeIf { it > 0 }?.let { it / lapM * 1000 } else parseClock(text)?.takeIf { it > 0 }
    if (perKm == null || perKm !in forma.core.run.RunPlan.PLAUSIBLE_PACE) return null
    val spread = if (lapM != null) 1000.0 / lapM else 5.0
    return forma.core.run.PaceRange((perKm - spread).roundToInt(), (perKm + spread).roundToInt())
}

/** Collapses the segment list: "Отрезки 5 × 3:00" instead of ten rows; on a stadium in laps. Third: the target. */
internal fun groupSegments(w: RunWorkout): List<Triple<String, String, String?>> {
    val out = mutableListOf<Triple<String, String, String?>>()
    val lapM = w.lapMeters
    fun target(s: forma.core.run.Segment): String? {
        val p = s.pace ?: return null
        return if (lapM != null) "круг ${Ru.lapRange(Track.lapSec(p.fast.toDouble(), lapM), Track.lapSec(p.slow.toDouble(), lapM))}"
        else "${Ru.pace(p.fast.toDouble())}–${Ru.pace(p.slow.toDouble())} мин/км"
    }
    fun len(s: forma.core.run.Segment) = s.laps?.let { Ru.laps(it) } ?: Ru.clock(s.seconds)
    val works = w.segments.filter { it.kind == SegmentKind.WORK || it.kind == SegmentKind.RUN }
    val rests = w.segments.filter { it.kind == SegmentKind.RECOVERY || it.kind == SegmentKind.WALK }
    w.segments.firstOrNull { it.kind == SegmentKind.WARMUP }?.let { out += Triple(CoachText.segmentName(w, 0), Ru.clock(it.seconds), null) }
    if (works.isNotEmpty()) {
        val same = works.all { len(it) == len(works.first()) }
        val name = when (w.type) {
            RunType.INTERVALS -> "Отрезки"
            RunType.TEMPO -> "Темповые отрезки"
            RunType.GOAL_PACE -> "Отрезки"
            RunType.RUN_WALK -> "Бег"
            RunType.TEST -> if (w.testMeters != null) "Забег" else "Контрольный забег"
            else -> "Бег"
        }
        val detail = if (same && works.size > 1) "${works.size} × ${len(works.first())}" else works.joinToString(" + ") { len(it) }
        out += Triple(name, detail, target(works.first()))
    }
    if (rests.isNotEmpty()) {
        val name = when (w.type) {
            RunType.RUN_WALK -> "Ходьба между"
            RunType.GOAL_PACE -> "Отдых шагом или трусцой"
            else -> "Отдых трусцой"
        }
        out += Triple(name, if (rests.all { it.seconds == rests.first().seconds }) "${rests.size} × ${Ru.clock(rests.first().seconds)}" else "${rests.size} ${Ru.plural(rests.size, "раз", "раза", "раз")}", null)
    }
    w.segments.lastOrNull { it.kind == SegmentKind.COOLDOWN }?.let { out += Triple(CoachText.segmentName(w, w.segments.lastIndex), Ru.clock(it.seconds), null) }
    return out
}

@Composable
private fun ToggleRow(title: String, subtitle: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.body(15.sp, FontWeight.SemiBold))
            Text(subtitle, style = T.secondary(13.sp))
        }
        Switch(
            value, onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = F.c.accent, checkedThumbColor = F.c.onAccent, uncheckedTrackColor = F.c.surface2, uncheckedBorderColor = F.c.line),
        )
    }
}

/** The saved run and its summary through a turn of the phone: the "what next" must not turn into "already saved". */
internal val SavedRunSaver = androidx.compose.runtime.saveable.Saver<Pair<Long, RunSummary>?, String>(
    save = { v -> v?.let { (id, sum) -> "$id|" + forma.app.data.AppJson.encodeToString(RunSummary.serializer(), sum) } },
    restore = { t ->
        runCatching { t.substringBefore('|').toLong() to forma.app.data.AppJson.decodeFromString(RunSummary.serializer(), t.substringAfter('|')) }.getOrNull()
    },
)

internal const val SAVE_FAILED = "Не сохранилось. Попробуй ещё раз."

/** A treadmill display's distance typed in km, metres; null when empty or not a distance of a run [sec] long. */
internal fun boardDistance(text: String, sec: Int): Double? {
    val m = parseNum(text)?.takeIf { it > 0 && it <= 100 }?.times(1000) ?: return null
    return m.takeIf { sec <= 0 || sec / (it / 1000) in forma.core.run.RunPlan.PLAUSIBLE_PACE }
}

/** A typed time-trial time ("5:52") over [meters], or null when it is not one: no colon, or a pace no one runs. */
internal fun trialSeconds(text: String, meters: Int): Int? {
    if (':' !in text) return null
    val t = parseClock(text)?.roundToInt() ?: return null
    return t.takeIf { it > 0 && it / (meters / 1000.0) in forma.core.run.RunPlan.PLAUSIBLE_PACE }
}

/** "в темпе", "быстро", "медленно" for a lap with a target; empty without one. */
private fun lapVerdict(l: Lap): String = when (l.verdict) {
    0 -> "в темпе"
    -1 -> "быстро"
    1 -> "медленно"
    else -> ""
}

@Composable
private fun lapColor(l: Lap): Color = when (l.verdict) {
    0 -> F.c.good
    -1 -> F.c.warn
    1 -> F.c.bad
    else -> F.c.text
}

/** Lap times from the lap button, rep by rep, each judged against its target. [test]: the reps are the time trial. */
@Composable
fun LapsCard(laps: List<Lap>, test: Boolean) {
    if (laps.isEmpty()) return
    SectionLabel("Круги")
    // The laps as bars (a half lap as a whole one's pace): an uneven run and a forgotten press are seen at a glance.
    if (laps.size >= 3) {
        forma.app.ui.components.BarChart(
            laps.map { it.seconds / it.part }, F.c.endurance.copy(alpha = 0.55f), height = 90.dp,
            floor = laps.minOf { it.seconds / it.part } * 0.85,
            xLabels = laps.indices.map { if (it == 0 || it == laps.lastIndex) "${it + 1}" else "" },
            description = "Время кругов по порядку. Чем выше столбик, тем медленнее круг.",
        )
    }
    FCard(gap = 0.dp) {
        val reps = laps.filter { it.rep != null }.groupBy { it.rep!! }
        val line = runLine()
        Column(Modifier.padding(vertical = 8.dp)) {
            reps.entries.forEachIndexed { i, (rep, ls) ->
                val on = line.fill.takeIf { i < reps.size - 1 }
                val total = ls.sumOf { it.seconds }
                val one = ls.singleOrNull()?.takeIf { it.verdict != null }
                forma.app.ui.components.Stop(
                    if (test) "Забег" else "Отрезок $rep", (one?.let { lapVerdict(it) + "  " } ?: "") + if (ls.size > 1) Ru.clock(total.roundToInt()) else Ru.lap(total),
                    line.fill, line.ink, above = line.fill.takeIf { i > 0 }, below = on, valueColor = one?.let { lapColor(it) } ?: F.c.text, ticked = true, minHeight = 40.dp,
                )
                if (ls.size > 1) StopWords(on) { LapLine(ls) }
            }
        }
        val free = laps.filter { it.rep == null }
        if (free.isNotEmpty()) {
            if (reps.isNotEmpty()) Hairline()
            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (reps.isEmpty()) "Круги по порядку" else "Круги между отрезками", style = T.body(15.sp, FontWeight.SemiBold))
                LapLine(free)
            }
        }
        val race = laps.filter { it.rep != null }
        if (test && race.isNotEmpty()) {
            // Evenness is the skill of the distance: the spread of the race's whole laps (not the half one at the start).
            val median = race.map { it.seconds }.sorted()[race.size / 2]
            val full = race.filter { it.seconds >= median * 0.75 }.map { it.seconds }
            Hairline()
            Text(
                (if (full.size >= 2) "Круги от ${Ru.lap(full.min())} до ${Ru.lap(full.max())}. " else "") +
                    "Оранжевый: начало слишком быстрое.",
                style = T.secondary(13.sp), modifier = Modifier.padding(top = 10.dp),
            )
        } else if (laps.groupBy { it.rep }.any { (rep, ls) -> (rep == null || ls.size > 1) && ls.any { it.verdict != null } }) {
            // Only where the laps stand in a row by colour alone; a rep of one lap has the word under it.
            Hairline()
            Text("Зелёный: в темпе. Оранжевый: быстрее. Красный: медленнее.", style = T.secondary(13.sp), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** "52 · 51 · 53" with each lap in the colour of its verdict. */
@Composable
private fun LapLine(laps: List<Lap>) {
    val colors = laps.map { lapColor(it) }
    val text = androidx.compose.ui.text.buildAnnotatedString {
        laps.forEachIndexed { i, l ->
            if (i > 0) append(" · ")
            // A lap GPS counted (no press) is roughly timed: "≈53".
            withStyle(androidx.compose.ui.text.SpanStyle(color = colors[i])) { append((if (l.rough) "≈" else "") + Ru.lap(l.seconds).removeSuffix(" с")) }
        }
    }
    Text(text, style = T.number(14.sp, FontWeight.SemiBold).copy(lineHeight = 22.sp))
}

/**
 * The tile of the reps' pace (after the run and in «История»): «Отрезки», a word that fits a third of a narrow screen
 * (a tile's label is one line, and «Темп отрезков» would end in «…» there); its caption «мин/км» says it is a pace.
 */
internal fun repsLabel(reps: Int): String = if (reps == 1) "Отрезок" else "Отрезки"

/** After the run: rate it, save it, see what changes. [workoutId] 0 means "not saved yet". */
@Composable
fun RunDoneScreen(workoutId: Long) {
    val repo = LocalRepo.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val tracker = remember { RunSession.tracker }
    // What the runner enters survives a turn of the phone. No effort is chosen for them: the next step depends on it,
    // and a value left as it was would count every run as "as planned".
    var rpe by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var saved by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = SavedRunSaver) { mutableStateOf<Pair<Long, RunSummary>?>(null) }
    var saving by remember { mutableStateOf(false) }
    // The save failed (the database, the disk): the run is kept, the runner tries again.
    var failed by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var testKm by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // On a treadmill (no GPS distance): the distance from its display.
    var boardKm by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // Reps as the runner did them (more than planned counts), prefilled with what the timer saw.
    val repsKind = tracker?.workout?.type.let { it == RunType.INTERVALS || it == RunType.TEMPO || it == RunType.GOAL_PACE }
    var reps by androidx.compose.runtime.saveable.rememberSaveable {
        mutableIntStateOf(tracker?.repsDone(android.os.SystemClock.elapsedRealtime()) ?: 0)
    }
    // A time trial over a distance: its time, prefilled from the lap button.
    var testTime by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(tracker?.takeIf { it.workout.testMeters != null }?.result(android.os.SystemClock.elapsedRealtime(), 5)?.testSeconds?.let { Ru.clock(it) } ?: "")
    }
    // An easy or long run kept going past its plan: the extra counts unless the runner says it was not running — but not
    // after the hour-long auto-stop, which is a phone forgotten in a pocket far more often than a run.
    // The loop's length as run, measured by GPS once the run is over (kept past the save, when the run itself is gone).
    var measuredLap by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
    var lapSet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(tracker?.workout?.lapMeters) }
    LaunchedEffect(tracker) {
        val t = tracker ?: return@LaunchedEffect
        if (measuredLap == null && t.workout.lapMeters != null && t.state == RunTracker.State.FINISHED) {
            measuredLap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { t.lapLength() }?.roundToInt()
        }
    }
    var countExtra by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(tracker?.let { (it.timelineMs(android.os.SystemClock.elapsedRealtime()) / 1000).toInt() - it.workout.totalSeconds < RunTracker.OVER_PLAN_LIMIT_SEC - 60 } ?: true)
    }

    if (workoutId != 0L) {
        // Opened from history: a saved run.
        HistoryItemScreen(workoutId)
        return
    }
    if (tracker == null && saved == null) {
        // Saved or thrown away already (another screen, another try).
        ScrollScreen(bottomInset = true) {
            TopBar("Пробежка", onBack = { nav.tab(Screen.Today) })
            Text("Эта пробежка уже сохранена или удалена. Если сохранена, она в истории.", style = T.body(15.sp))
            PrimaryButton("На главную", { nav.tab(Screen.Today) }, Modifier.fillMaxWidth())
        }
        return
    }
    // Back keeps the run: it waits on the main screen until it is saved or thrown away.
    androidx.activity.compose.BackHandler(enabled = saved == null) { nav.tab(Screen.Today) }
    if (confirmDiscard) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Не сохранять пробежку?") },
            text = { Text("Пробежка пропадёт, план бега не изменится.") },
            confirmButton = {
                androidx.compose.material3.TextButton({ confirmDiscard = false; RunSession.clear(); nav.tab(Screen.Today) }) {
                    Text("Удалить", color = F.c.bad)
                }
            },
            dismissButton = { androidx.compose.material3.TextButton({ confirmDiscard = false }) { Text("Отмена") } },
            containerColor = F.c.surface, titleContentColor = F.c.text, textContentColor = F.c.text2,
        )
    }
    val nowMs = android.os.SystemClock.elapsedRealtime()
    ScrollScreen(bottomInset = true) {
        val s = saved
        if (s == null && tracker != null) {
            val result = tracker.result(nowMs, rpe)
            Box(Modifier.padding(top = 8.dp)) { DoneHead(null, if (tracker.workout.isOpenEnded) "Свободный бег" else runName(tracker.workout), runLine(), null, "Пробежка закончена") }
            // «Стоп» held by mistake: the same run goes on from where it stopped, until it is saved. Not a session that
            // ended with its plan: it would end again at once. Not while it is being saved (the save clears the run from
            // under the run screen when it ends), nor once it is in history (a save cut off after the run was stored, the
            // phone turned): a save of the same start returns the run stored, and what was run after it would be lost.
            val stored by androidx.compose.runtime.produceState<Boolean?>(null, saving) {
                // A database that fails here would fail the save too: the run is not in history, it may go on.
                value = try {
                    repo.db.workouts().runStartedAt(RunSession.startedAtWall) != null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
            }
            if (tracker.reopenable(nowMs) && !saving && stored == false) {
                val context = androidx.compose.ui.platform.LocalContext.current
                GhostButton("Продолжить пробежку", {
                    if (RunSession.reopen(android.os.SystemClock.elapsedRealtime())) {
                        RunService.send(context, RunService.ACTION_REOPEN)
                        nav.replaceTop(Screen.RunActive)
                    }
                }, Modifier.fillMaxWidth(), height = 48.dp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Время", Ru.clock(result.durationSec), if (tracker.workout.isOpenEnded) "" else "${(result.completed * 100).roundToInt()}% плана", F.c.text, Modifier.weight(1f))
                val lapM = tracker.workout.lapMeters
                if (lapM != null && result.distanceM == null) {
                    // A stadium without GPS: the laps tell the story.
                    val n = tracker.laps.size
                    StatTile("Круги", "$n", Ru.plural(n, "круг", "круга", "кругов") + " нажато", F.c.endurance, Modifier.weight(1f))
                    StatTile("Отрезки", result.workPace?.let { Ru.lap(Track.lapSec(it, lapM)) } ?: "—", "средний круг", F.c.text, Modifier.weight(1f))
                } else {
                    StatTile("Дистанция", result.distanceM?.let { Ru.distance(it) } ?: "—", "", F.c.endurance, Modifier.weight(1f))
                    val repsCount = tracker.workout.reps
                    if (repsKind && repsCount > 0) {
                        // The reps' own pace: the whole session's, warm-up and rests in it, would read as a failed one.
                        StatTile(repsLabel(repsCount), result.workPace?.let { Ru.pace(it) } ?: "—", "мин/км", F.c.text, Modifier.weight(1f))
                    } else {
                        // The pace of the distance and the time beside it, as the run is saved and «История» shows it: on a
                        // stadium the laps or GPS, whichever saw more — not GPS's metres alone, short on the bends.
                        val pace = result.distanceM?.takeIf { it > 50 }?.let { result.durationSec / (it / 1000.0) }
                        StatTile("Темп", pace?.let { Ru.pace(it) } ?: "—", result.cadence?.let { "средний · $it шаг/мин" } ?: "средний", F.c.text, Modifier.weight(1f))
                    }
                }
            }
            LapLengthCard(lapSet, measuredLap)
            val w = tracker.workout
            val testM = w.testMeters
            if (testM != null) {
                val lapM = w.lapMeters
                NumberField(
                    testTime, { testTime = it },
                    "Время забега, ${lapM?.let { "${Ru.laps(testM.toDouble() / it)} — " } ?: ""}$testM м",
                    "мм:сс", keyboard = KeyboardType.Text, placeholder = "5:45",
                )
                val typed = trialSeconds(testTime, testM)
                Text(
                    when {
                        testTime.isNotBlank() && typed == null -> "Не похоже на время забега. Впиши минуты и секунды через двоеточие, например 5:52."
                        result.testSeconds != null && tracker.laps.any { it.rough } -> "Время по кнопке «Круг» и GPS. Круг без нажатия засчитан примерно (±2–3 с). Если есть время с секундомера, поправь."
                        result.testSeconds != null && tracker.laps.any { it.auto } -> "Время по GPS: круги засчитаны на линии стадиона, до нескольких десятых. Если есть время с секундомера, поправь."
                        result.testSeconds != null -> "Время по кнопке «Круг». Если есть время с секундомера, поправь."
                        // Read as the plan will read it: on the loop GPS measured when the lap length set is off.
                        else -> (forma.core.run.RunPlan.onMeasuredLoop(w, result)?.let { (lw, lr) -> forma.core.run.RunPlan.held(lw, lr) } ?: forma.core.run.RunPlan.held(w, result))?.let { h ->
                            "Форма посчитается по первым ${h.meters.roundToInt()} м (${Ru.clock(h.seconds.roundToInt())}). Если есть время с секундомера, впиши его."
                        } ?: "Впиши время с секундомера, иначе форму не посчитать."
                    },
                    style = T.secondary(13.sp).copy(color = if (testTime.isNotBlank() && typed == null) F.c.warn else F.c.text2),
                )
            }
            // Past the plan of an easy or long run: the extra minutes grow the next one, so they must be real.
            val over = if (w.continuable) ((tracker.timelineMs(nowMs) / 1000).toInt() - w.totalSeconds).coerceAtLeast(0) else 0
            if (over >= 60) {
                FCard(gap = 4.dp) {
                    Toggle(
                        "Сверх плана +${Ru.clock(over)}",
                        if (countExtra) "Считается. Если было легко, следующая станет длиннее" else "Не считается",
                        countExtra,
                    ) { countExtra = it }
                }
            } else if (w.type == RunType.TEST && w.testMeters == null && result.workDistanceM == null) {
                NumberField(testKm, { testKm = it }, "Дистанция за 12 минут (если без GPS)", "км")
            }
            // A treadmill (or GPS off): the distance shown on its display, instead of none or the steps' rough one.
            val board = w.lapMeters == null && w.type != RunType.TEST && (result.distanceM == null || !RunSession.gpsEnabled)
            if (board) {
                NumberField(boardKm, { boardKm = it }, "Дистанция с табло", "км", placeholder = result.distanceM?.let { Ru.one(it / 1000) } ?: "5,0")
                val boardBad = boardKm.isNotBlank() && boardDistance(boardKm, result.durationSec) == null
                Text(
                    when {
                        boardBad -> "Не похоже на дистанцию за это время. Впиши километры, например 5,2."
                        result.distanceM != null -> "Без GPS дистанция посчитана по шагам, примерно. Если это беговая дорожка, впиши с табло."
                        else -> "Если это беговая дорожка, впиши дистанцию с табло."
                    },
                    style = T.secondary(13.sp).copy(color = if (boardBad) F.c.warn else F.c.text2),
                )
            }
            if (repsKind && w.reps > 0) {
                SectionLabel("Сколько отрезков получилось")
                Stepper(
                    "$reps", "из ${w.reps}", { reps = (reps - 1).coerceAtLeast(0) }, { reps = (reps + 1).coerceAtMost(w.reps + 4) },
                    Modifier.fillMaxWidth(), minusLabel = "Меньше отрезков", plusLabel = "Больше отрезков",
                )
                Text(
                    when {
                        reps > w.reps -> "Больше плана. Если было нетяжело, в следующий раз прибавим."
                        reps == w.reps -> "Ровно по плану."
                        else -> "Меньше плана. Повторим эту тренировку."
                    },
                    style = T.secondary(13.sp),
                )
            }
            // No laps here: the rating and «Сохранить» stay on the first screen, still out of breath. The laps come right
            // after the save, and in «История».
            SectionLabel("Насколько тяжело было?")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..5).forEach { v -> Chip("$v", rpe == v, { rpe = v }, Modifier.weight(1f), minWidth = 0.dp) } }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (6..10).forEach { v -> Chip("$v", rpe == v, { rpe = v }, Modifier.weight(1f), minWidth = 0.dp) } }
            Text(
                Texts.RPE.firstOrNull { it.first == rpe }?.second ?: "1 легко, 10 на пределе",
                style = T.secondary(14.sp),
            )
            PrimaryButton(if (saving) "Сохраняю…" else if (rpe == 0) "Сначала оценка" else "Сохранить", {
                if (saving || rpe == 0) return@PrimaryButton
                saving = true
                failed = false
                scope.launch {
                    try {
                        var r = tracker.result(android.os.SystemClock.elapsedRealtime(), rpe)
                        parseNum(testKm)?.let { km -> if (r.workDistanceM == null) r = r.copy(workDistanceM = km * 1000) }
                        boardDistance(boardKm, r.durationSec)?.let { m -> r = r.copy(distanceM = m) }
                        tracker.workout.testMeters?.let { m -> r = r.copy(testSeconds = trialSeconds(testTime, m)) }
                        if (repsKind) r = r.copy(reps = reps)
                        if (!countExtra && tracker.workout.continuable) {
                            val extra = ((tracker.timelineMs(android.os.SystemClock.elapsedRealtime()) / 1000).toInt() - tracker.workout.totalSeconds).coerceAtLeast(0)
                            val kept = (r.durationSec - extra).coerceAtLeast(1)
                            // The distance of the time kept, at the run's own pace: else the pace in history is a fiction.
                            val share = kept.toDouble() / r.durationSec.coerceAtLeast(1)
                            r = r.copy(durationSec = kept, distanceM = r.distanceM?.let { it * share })
                        }
                        val points = RunSession.points.map { TrackPointEntity(0, it.timeMs, it.lat, it.lon, it.accuracy) }
                        // The day it was run: a run brought back after the app was closed may be saved days later. A save
                        // that fails keeps the run (on its screen and on disk) for another try.
                        val done = try {
                            repo.saveRun(tracker.workout, r, RunSession.startedAtWall, points, repo.dayOf(RunSession.startedAtWall))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed = true
                            null
                        }
                        if (done != null) {
                            saved = done
                            // The stadium's line as the presses placed it, and the strides measured where GPS was good: next
                            // time GPS laps count from the first one, and steps give the distance where GPS is lost. The
                            // run is saved already: a failure here must not offer to save it twice.
                            val line = tracker.keptLine()
                            val loop = tracker.loopGround()
                            val strides = tracker.strideSamples()
                            if (line != null || strides.isNotEmpty() || loop != null) {
                                runCatching {
                                    repo.updateSettings { st ->
                                        st.copy(
                                            trackLine = line?.let { listOf(it.first, it.second) } ?: st.trackLine,
                                            trackLoop = loop ?: st.trackLoop,
                                            strideSamples = (st.strideSamples + strides.map { listOf(it.first, it.second) }).takeLast(150),
                                        )
                                    }
                                }
                            }
                            RunSession.clear()
                        }
                    } finally {
                        saving = false
                    }
                }
            }, Modifier.fillMaxWidth(), color = F.c.endurance, textColor = F.c.onData, enabled = !saving && rpe > 0)
            if (failed) Text(SAVE_FAILED, style = T.body(14.sp, FontWeight.SemiBold).copy(color = F.c.warn))
            Box(
                Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).clip(RoundedCornerShape(F.shape.radiusSmall))
                    .clickable(enabled = !saving, role = Role.Button, onClick = { confirmDiscard = true })
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Не сохранять", style = T.secondary(14.sp)) }
        } else if (s != null) {
            FitTitle(titleText("Сохранено"), style = T.screenTitle(), modifier = Modifier.padding(top = 12.dp))
            LapLengthCard(lapSet, measuredLap)
            // How it went and why, from what was saved.
            val w by remember(s.first) { repo.db.workouts().observe(s.first) }.collectAsState(initial = null)
            val run by androidx.compose.runtime.produceState<forma.app.data.RunEntity?>(null, s.first) { value = repo.db.runs().get(s.first) }
            val savedW = w
            val savedRun = run
            if (savedW != null && savedRun != null) RunDebrief(savedW, savedRun, s.second)
            if (savedW != null && savedRun != null) CoachReviewCard(savedW.id, savedW.title, java.time.LocalDate.ofEpochDay(savedW.epochDay))
            // The plan the run was run to: a shorter run than usual says so instead of "the length stays".
            val savedPlan = remember(savedRun) {
                savedRun?.let { runCatching { forma.app.data.AppJson.decodeFromString(RunWorkout.serializer(), it.planJson) }.getOrNull() }
            }
            // «Что изменилось в плане», as in «История»: «Дальше по плану» below is the next day's session.
            Section("Что изменилось в плане", gap = 0.dp) {
                s.second.outcomes.forEachIndexed { i, o ->
                    if (i > 0) Hairline()
                    Text(Texts.run(o, plan = savedPlan), style = T.body(15.sp), modifier = Modifier.padding(vertical = 12.dp))
                }
                if (s.second.outcomes.isEmpty()) Text("Пробежка записана в историю.", style = T.body(15.sp), modifier = Modifier.padding(vertical = 12.dp))
            }
            LapsCard(s.second.laps, test = s.second.outcomes.any { it is forma.core.run.RunOutcome.TestTime || it is forma.core.run.RunOutcome.TestFromPart || it is forma.core.run.RunOutcome.TestStopped })
            // No «Нагрузка: 345 (оценка × минуты)» here: how the load adds up is in «Прогресс».
            NextSessions(forma.app.ui.rememberToday(repo))
            NextToday { nav.tab(Screen.Today) }
        }
    }
}


