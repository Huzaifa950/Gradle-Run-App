package com.autorun.app.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.autorun.app.AutoRunApp
import com.autorun.app.data.RunDatabase
import com.autorun.app.data.RunEntity
import com.autorun.app.logic.BestEfforts
import com.autorun.app.logic.Format
import com.autorun.app.logic.InsightKind
import com.autorun.app.logic.Insights
import com.autorun.app.logic.Phase
import com.autorun.app.logic.RecorderEvent
import com.autorun.app.logic.RunRecorder
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that records a run with GPS. Started either by activity recognition
 * (auto, needs confirming by GPS speed first) or by the Start button (manual).
 */
class RunTrackingService : Service() {

    companion object {
        private const val TAG = "AutoRun"
        const val ACTION_START_AUTO = "com.autorun.app.START_AUTO"
        const val ACTION_START_MANUAL = "com.autorun.app.START_MANUAL"
        const val ACTION_STOP = "com.autorun.app.STOP"
        const val ACTION_CANCEL = "com.autorun.app.CANCEL"

        /** Fixes less accurate than this are ignored. */
        private const val MAX_ACCURACY_M = 25f
        /** Distance only accumulates once you are this far from the last anchor (filters GPS jitter). */
        private const val MIN_STEP_M = 5.0
        /** Faster than this between fixes is a GPS jump, not running. */
        private const val MAX_SPEED_MPS = 12.0

        fun startManual(context: Context) = ContextCompat.startForegroundService(
            context, Intent(context, RunTrackingService::class.java).setAction(ACTION_START_MANUAL)
        )

        fun stop(context: Context) {
            context.startService(Intent(context, RunTrackingService::class.java).setAction(ACTION_STOP))
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, RunTrackingService::class.java).setAction(ACTION_CANCEL))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var fused: FusedLocationProviderClient
    private var recorder: RunRecorder? = null
    private var autoStarted = false
    private var anchor: Location? = null
    private var lastFixAt = 0L
    private var ticker: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onLocation(it) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                if (recorder != null) finish(auto = false) else stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                abandon()
                return START_NOT_STICKY
            }
        }

        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val now = System.currentTimeMillis()
        val r = recorder
        if (intent?.action == ACTION_START_MANUAL) {
            if (r == null) begin(manual = true) else r.confirmNow(now)
        } else if (r == null) {
            begin(manual = false)
        }
        publish()
        return START_NOT_STICKY
    }

    private fun stopPendingIntent(): PendingIntent = PendingIntent.getService(
        this, 2, Intent(this, RunTrackingService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun goForeground(): Boolean {
        val n = Notifications.tracking(this, "AutoRun", "Getting GPS…", stopPendingIntent())
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(Notifications.ID_TRACKING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(Notifications.ID_TRACKING, n)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
            false
        }
    }

    private fun begin(manual: Boolean) {
        val now = System.currentTimeMillis()
        autoStarted = !manual
        recorder = RunRecorder(now, startConfirmed = manual)
        anchor = null
        lastFixAt = 0L
        acquireWakeLock()
        startLocationUpdates()
        ticker = scope.launch {
            while (isActive) {
                delay(1000)
                onTick()
            }
        }
        Log.i(TAG, if (manual) "Manual run started" else "Auto-detected run, confirming with GPS")
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            Log.w(TAG, "No location permission")
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(1000L)
            .setWaitForAccurateLocation(false)
            .build()
        try {
            fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            Log.w(TAG, "Location updates refused", e)
        }
    }

    private fun onLocation(loc: Location) {
        val r = recorder ?: return
        val now = System.currentTimeMillis()
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return
        lastFixAt = now

        var delta = 0.0
        val a = anchor
        if (a == null) {
            anchor = loc
        } else {
            val d = a.distanceTo(loc).toDouble()
            val dt = (loc.elapsedRealtimeNanos - a.elapsedRealtimeNanos) / 1e9
            if (d >= MIN_STEP_M) {
                if (dt > 0 && d / dt > MAX_SPEED_MPS) {
                    // GPS jump. Ignore it, but re-anchor if we've been stuck for a while.
                    if (dt > 10) anchor = loc
                } else {
                    delta = d
                    anchor = loc
                }
            }
        }
        val speed = if (loc.hasSpeed()) loc.speed.toDouble() else delta

        if (r.onSample(now, delta, speed) == RecorderEvent.Confirmed) {
            Log.i(TAG, "Run confirmed")
        }
        handleTick(r, now)
    }

    private fun onTick() {
        val r = recorder ?: return
        handleTick(r, System.currentTimeMillis())
    }

    private fun handleTick(r: RunRecorder, now: Long) {
        when (r.tick(now)) {
            RecorderEvent.CandidateTimedOut -> abandon()
            RecorderEvent.AutoStop -> finish(auto = true)
            else -> publish()
        }
    }

    private fun publish() {
        val r = recorder ?: return
        val now = System.currentTimeMillis()
        val live = LiveRun(
            phase = if (r.phase == Phase.RUNNING) LivePhase.RUNNING else LivePhase.DETECTING,
            elapsedMs = r.elapsedMs(now),
            distanceM = r.distanceM,
            currentSpeedMps = r.smoothedSpeedMps,
            autoStarted = autoStarted,
            gpsOk = now - lastFixAt < 5000,
        )
        RunState.update(live)

        val (title, text) = if (live.phase == LivePhase.RUNNING) {
            "Running · ${Format.duration(live.elapsedMs)}" to
                "${Format.km(live.distanceM)} km · ${Format.pace(live.elapsedMs, live.distanceM)} /km"
        } else {
            "Checking if you're running…" to (if (live.gpsOk) "GPS ready" else "Waiting for GPS")
        }
        getSystemService(NotificationManager::class.java)
            .notify(Notifications.ID_TRACKING, Notifications.tracking(this, title, text, stopPendingIntent()))
    }

    /** Drop the current attempt without saving (false auto-detection or user cancel). */
    private fun abandon() {
        Log.i(TAG, "Run abandoned")
        stopTracking()
        RunState.reset()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun finish(auto: Boolean) {
        val r = recorder ?: return
        val result = r.finish(System.currentTimeMillis(), auto)
        val worthSaving = r.isWorthSaving(result)
        val wasAutoStarted = autoStarted
        stopTracking()
        RunState.reset()

        if (worthSaving) {
            val app = applicationContext
            (application as AutoRunApp).appScope.launch {
                val efforts = BestEfforts.all(result.points)
                val dao = RunDatabase.get(app).runDao()
                val id = dao.insert(
                    RunEntity(
                        startTime = result.startTimeMs,
                        endTime = result.endTimeMs,
                        durationMs = result.durationMs,
                        distanceM = result.distanceM,
                        best1kMs = efforts[1000],
                        best5kMs = efforts[5000],
                        best10kMs = efforts[10000],
                        autoStarted = wasAutoStarted,
                        autoStopped = result.autoStopped,
                    )
                )
                val all = dao.getAll().map { it.toSummary() }
                val me = all.first { it.id == id }
                val insights = Insights.forRun(me, all)
                val headline = insights.firstOrNull { it.kind != InsightKind.INFO } ?: insights.firstOrNull()
                Notifications.showRunSaved(
                    app,
                    "Run saved: ${Format.km(result.distanceM)} km in ${Format.duration(result.durationMs)}" +
                        if (auto) " (auto-stopped)" else "",
                    headline?.text ?: "Nice work."
                )
            }
        } else {
            Log.i(TAG, "Run too short, not saved (${result.distanceM} m)")
        }

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopTracking() {
        recorder = null
        ticker?.cancel()
        ticker = null
        fused.removeLocationUpdates(callback)
        releaseWakeLock()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoRun:tracking")
            .apply { acquire(6 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        if (recorder != null) stopTracking()
        scope.cancel()
        super.onDestroy()
    }
}
