package tools.apachi.gnssspoofdetector

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import tools.apachi.gnssspoofdetector.core.EventTracker
import tools.apachi.gnssspoofdetector.core.Fix
import tools.apachi.gnssspoofdetector.core.GpsState
import tools.apachi.gnssspoofdetector.core.NmeaFixes
import tools.apachi.gnssspoofdetector.core.SpoofDetector
import tools.apachi.gnssspoofdetector.core.SpoofEvent
import tools.apachi.gnssspoofdetector.core.Verdict
import tools.apachi.gnssspoofdetector.ui.AlarmActivity
import tools.apachi.gnssspoofdetector.ui.MainActivity
import tools.apachi.gnssspoofdetector.ui.Texts

/**
 * Watches the phone's GPS while the user has monitoring on: a foreground service of type `location` that feeds
 * the `gps` provider's fixes, and nothing else, to [SpoofDetector] (no network position, no mobile network, no
 * internet), keeps the history through [EventTracker] and raises the alarm (sound, vibration, a full-screen notification) when an
 * event starts. The verdict is asked for at every fix and once a second (for what only time changes: a fix going
 * stale, the ringing running out). Positions stay in memory: nothing here writes one to the preferences, the
 * history, the watch record ([WatchStore]: times only) or a log. Everything runs on the main thread: the callbacks, the ticker and the commands.
 */
class MonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private lateinit var lm: LocationManager
    private lateinit var nm: NotificationManager
    private lateinit var settings: Settings
    private lateinit var history: HistoryStore
    private lateinit var watch: WatchStore
    private lateinit var player: AlarmPlayer

    private var running = false
    private var prefsJob: Job? = null
    private var prefs = Prefs()
    private var detector = SpoofDetector()
    private var tracker = EventTracker()
    private val nmea = NmeaFixes()

    private var requestedIntervalS = -1
    private var nmeaOn = false
    private var lastMockNs = NEVER
    private var lastNmeaFixNs = NEVER
    private var locationOff = false
    private var ringSinceNs = 0L
    private var test = false
    private var testUntilNs = 0L
    private var ticks = 0L
    private var shownState: GpsState? = null
    private var shownLocationOff = false
    private var alarmReasons: List<String> = emptyList()

    private val gpsListener = locationListener(::onGps)
    private val nmeaListener = OnNmeaMessageListener { message, _ -> onNmea(message) }
    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            tick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(LocationManager::class.java)
        nm = getSystemService(NotificationManager::class.java)
        settings = Settings.get(this)
        history = HistoryStore.get(this)
        watch = WatchStore.get(this)
        player = AlarmPlayer(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                settings.update { it.copy(monitoring = false) }
                end()
                return START_NOT_STICKY
            }
            ACTION_SILENCE -> if (running) silence()
            ACTION_TRUST -> if (running) trust()
            ACTION_TEST -> if (running) startTest()
            else -> if (!running && !begin()) {
                // Started without the permission, or by the system at a moment Android refuses a foreground start.
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (!running) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (running) end()
        scope.cancel()
        super.onDestroy()
    }

    private fun begin(): Boolean {
        prefs = settings.values.value
        if (!prefs.monitoring || !hasLocationPermission(this)) return false
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, ID_MONITOR, monitorNotification(GpsState.NO_FIX, false), type)
        } catch (e: Exception) {
            return false
        }
        running = true
        detector = SpoofDetector(prefs.detectorConfig())
        tracker = EventTracker()
        val now = SystemClock.elapsedRealtimeNanos()
        shownState = GpsState.NO_FIX
        shownLocationOff = false
        requestGps(prefs.intervalS)
        prefsJob?.cancel()
        prefsJob = scope.launch { settings.values.collect(::onPrefs) }
        handler.post(ticker)
        publish(detector.verdict(now), now)
        return true
    }

    private fun end() {
        if (running) {
            running = false
            prefsJob?.cancel()
            prefsJob = null
            handler.removeCallbacks(ticker)
            try {
                lm.removeUpdates(gpsListener)
            } catch (e: Exception) {
                // nothing was registered
            }
            setNmea(false)
            tracker.stop(System.currentTimeMillis())?.let { history.put(it.event) }
            player.stop()
            nm.cancel(ID_ALARM)
            test = false
        }
        Live.state.value = LiveState()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun onPrefs(p: Prefs) {
        if (!running) return
        val old = prefs
        prefs = p
        if (!p.monitoring) {
            end()
            return
        }
        if (p.detectorConfig() != old.detectorConfig()) detector.configure(p.detectorConfig())
        if (p.intervalS != requestedIntervalS) requestGps(p.intervalS)
        if (player.ringing && (p.sound != old.sound || p.vibrate != old.vibrate)) player.start(p.sound, p.vibrate)
    }

    @SuppressLint("MissingPermission")
    private fun requestGps(intervalS: Int) {
        try {
            lm.removeUpdates(gpsListener)
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, intervalS * 1000L, 0f, gpsListener, Looper.getMainLooper())
            }
            requestedIntervalS = intervalS
        } catch (e: Exception) {
            // permission withdrawn, or no such provider: the state reads "no fix"
        }
    }

    private fun onGps(l: Location) {
        if (!running) return
        val atNs = l.elapsedRealtimeNanos
        if (l.isMockFix) {
            // Another app's mock location: its fixes say nothing about the receiver. Try the receiver's own sentences.
            lastMockNs = atNs
            detector.onMockFix(atNs)
            setNmea(true)
            return
        }
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val wallAtFix = System.currentTimeMillis() - (nowNs - atNs) / 1_000_000
        detector.onGnssFix(
            Fix(
                lat = l.latitude,
                lon = l.longitude,
                accuracyM = if (l.hasAccuracy()) l.accuracy.toDouble() else 0.0,
                atNs = atNs,
                utcMs = l.time.takeIf { it > 0 },
                speedMps = if (l.hasSpeed()) l.speed.toDouble() else Double.NaN,
            ),
            wallAtFix,
        )
        // Judge at once: with the screen off the phone may sleep between fixes and hold the one-second timer back.
        tick()
    }

    private fun onNmea(sentence: String) {
        if (!running) return
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (nowNs - lastMockNs > MOCK_RECENT_NS) {
            // The mock is gone: the provider's own fixes are the receiver's again.
            setNmea(false)
            return
        }
        nmea.onNmea(sentence, nowNs)?.let {
            detector.onGnssFix(it)
            lastNmeaFixNs = nowNs
            tick()
        }
    }

    @SuppressLint("MissingPermission")
    private fun setNmea(on: Boolean) {
        if (on == nmeaOn) return
        try {
            if (on) lm.addNmeaListener(nmeaListener, handler) else lm.removeNmeaListener(nmeaListener)
            nmeaOn = on
        } catch (e: Exception) {
            // no NMEA on this phone: the state reads "replaced by another app"
        }
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtimeNanos()
        val wall = System.currentTimeMillis()
        if (ticks++ % 5 == 0L) {
            locationOff = !LocationManagerCompat.isLocationEnabled(lm) ||
                !runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        }
        val v = detector.verdict(now)
        onChange(tracker.update(v, now, wall), v)
        // The time the checks could judge the GPS: what the Timeline page's statistics divide by.
        if (v.state == GpsState.OK || v.state == GpsState.SPOOFED) watch.touch(wall)

        if (test && now >= testUntilNs) endTest()
        if (player.ringing && !test && prefs.silenceAfterMin > 0 && now - ringSinceNs >= prefs.silenceAfterMin * 60_000_000_000L) {
            player.stop()
        }
        if (v.state != shownState || locationOff != shownLocationOff) {
            shownState = v.state
            shownLocationOff = locationOff
            nm.notify(ID_MONITOR, monitorNotification(v.state, locationOff))
        }
        publish(v, now)
    }

    private fun onChange(change: EventTracker.Change?, v: Verdict) {
        when (change) {
            is EventTracker.Change.Started -> {
                history.put(change.event)
                test = false
                ring()
                alarmReasons = change.event.reasons
                nm.notify(ID_ALARM, alarmNotification(v, fullScreen = true))
            }
            is EventTracker.Change.Updated -> {
                history.put(change.event)
                if (change.event.reasons != alarmReasons) {
                    alarmReasons = change.event.reasons
                    nm.notify(ID_ALARM, alarmNotification(v, fullScreen = false))
                }
            }
            is EventTracker.Change.Ended -> {
                history.put(change.event)
                player.stop()
                nm.cancel(ID_ALARM)
                if (!change.event.falseAlarm) nm.notify(ID_ENDED, endedNotification(change.event))
            }
            null -> Unit
        }
    }

    private fun ring() {
        player.start(prefs.sound, prefs.vibrate)
        ringSinceNs = SystemClock.elapsedRealtimeNanos()
    }

    /** The user silenced the alarm: the event goes on, quietly. */
    private fun silence() {
        if (test) {
            endTest()
            return
        }
        player.stop()
        tracker.acknowledge(System.currentTimeMillis())?.let { history.put(it.event) }
        val now = SystemClock.elapsedRealtimeNanos()
        val v = detector.verdict(now)
        if (tracker.open != null) nm.notify(ID_ALARM, alarmNotification(v, fullScreen = false))
        publish(v, now)
    }

    /** The user says the GPS is right: a false alarm. */
    private fun trust() {
        detector.trustCurrent()
        player.stop()
        tracker.dismissAsFalse(System.currentTimeMillis())?.let { history.put(it.event) }
        nm.cancel(ID_ALARM)
        val now = SystemClock.elapsedRealtimeNanos()
        publish(detector.verdict(now), now)
    }

    private fun startTest() {
        if (tracker.open != null || test) return
        val now = SystemClock.elapsedRealtimeNanos()
        test = true
        testUntilNs = now + TEST_NS
        ring()
        nm.notify(ID_ALARM, alarmNotification(null, fullScreen = true))
        publish(detector.verdict(now), now)
    }

    private fun endTest() {
        if (!test) return
        test = false
        if (tracker.open == null) {
            player.stop()
            nm.cancel(ID_ALARM)
        }
        val now = SystemClock.elapsedRealtimeNanos()
        publish(detector.verdict(now), now)
    }

    private fun publish(v: Verdict, nowNs: Long) {
        Live.state.value = LiveState(
            running = running,
            verdict = v,
            viaNmea = nowNs - lastMockNs <= MOCK_RECENT_NS && nowNs - lastNmeaFixNs <= MOCK_RECENT_NS,
            locationOff = locationOff,
            open = tracker.open,
            ringing = player.ringing,
            test = test,
            nowNs = nowNs,
        )
    }

    private fun createChannels() {
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, getString(R.string.ch_monitor), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            // The service plays the alarm tone itself (alarm volume, looping), so the channel is silent.
            NotificationChannel(CH_ALARM, getString(R.string.ch_alarm), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_EVENTS, getString(R.string.ch_events), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun activity(cls: Class<*>, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        this,
        requestCode,
        Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun command(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, MonitorService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun monitorNotification(state: GpsState, locationOff: Boolean): Notification {
        val title = when {
            state == GpsState.SPOOFED -> R.string.state_spoofed_title
            locationOff -> R.string.state_location_off_title
            state == GpsState.OK -> R.string.state_ok_title
            state == GpsState.MOCKED -> R.string.state_mocked_title
            else -> R.string.state_nofix_title
        }
        return NotificationCompat.Builder(this, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(title))
            .setContentText(getString(R.string.notif_monitor_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(activity(MainActivity::class.java, 1))
            .addAction(0, getString(R.string.notif_stop), command(ACTION_STOP, 10))
            .build()
    }

    /** The alarm of the event going on; [v] null = the test alarm. */
    private fun alarmNotification(v: Verdict?, fullScreen: Boolean): Notification {
        val lines = v?.reasons?.map { Texts.reason(resources, it) } ?: listOf(getString(R.string.test_text))
        val b = NotificationCompat.Builder(this, CH_ALARM)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setColor(ALARM_COLOR)
            .setContentTitle(getString(if (v == null) R.string.test_title else R.string.state_spoofed_title))
            .setContentText(lines.firstOrNull())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(activity(AlarmActivity::class.java, 2))
        if (fullScreen) b.setFullScreenIntent(activity(AlarmActivity::class.java, 2), true)
        if (v == null) {
            b.addAction(0, getString(R.string.btn_stop_test), command(ACTION_SILENCE, 11))
        } else {
            if (player.ringing) b.addAction(0, getString(R.string.notif_silence), command(ACTION_SILENCE, 11))
            b.addAction(0, getString(R.string.notif_trust), command(ACTION_TRUST, 12))
        }
        return b.build()
    }

    private fun endedNotification(e: SpoofEvent): Notification {
        val lastedS = ((e.endMs ?: e.lastSeenMs) - e.startMs) / 1000.0
        return NotificationCompat.Builder(this, CH_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.notif_ended_title))
            .setContentText(getString(R.string.notif_ended_text, Texts.duration(resources, lastedS)))
            .setAutoCancel(true)
            .setContentIntent(activity(MainActivity::class.java, 1))
            .build()
    }

    companion object {
        const val ACTION_START = "tools.apachi.gnssspoofdetector.START"
        const val ACTION_STOP = "tools.apachi.gnssspoofdetector.STOP"
        const val ACTION_SILENCE = "tools.apachi.gnssspoofdetector.SILENCE"
        const val ACTION_TRUST = "tools.apachi.gnssspoofdetector.TRUST"
        const val ACTION_TEST = "tools.apachi.gnssspoofdetector.TEST"

        private const val CH_MONITOR = "monitor"
        private const val CH_ALARM = "alarm"
        private const val CH_EVENTS = "events"
        private const val ID_MONITOR = 1
        private const val ID_ALARM = 2
        private const val ID_ENDED = 3
        private const val ALARM_COLOR = 0xFFB3261E.toInt()

        private const val TICK_MS = 1_000L
        private const val MOCK_RECENT_NS = 30_000_000_000L
        private const val TEST_NS = 20_000_000_000L

        /** "Not yet" for a time in ns: far in the past, and `now - NEVER` still does not overflow. */
        private const val NEVER = Long.MIN_VALUE / 2

        fun hasLocationPermission(ctx: Context): Boolean =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Monitoring on: call with the location permission granted, from the foreground. */
        fun start(ctx: Context) {
            Settings.get(ctx).update { it.copy(monitoring = true) }
            ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java).setAction(ACTION_START))
        }

        fun stop(ctx: Context) {
            // The running service sees the setting change and ends itself; nothing to do when it is not running.
            Settings.get(ctx).update { it.copy(monitoring = false) }
        }

        /** [ACTION_SILENCE], [ACTION_TRUST] or [ACTION_TEST] to the running service. */
        fun command(ctx: Context, action: String) {
            if (!Live.state.value.running) return
            try {
                ctx.startService(Intent(ctx, MonitorService::class.java).setAction(action))
            } catch (e: Exception) {
                // the app went to the background between the tap and here
            }
        }
    }
}
