package com.autorun.app.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

private const val TAG = "AutoRun"

/**
 * Uses Google's on-device Activity Recognition to get woken up when the phone notices you have
 * started running. The app does not need to be open, and no GPS is used while waiting.
 */
object ActivityDetection {

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ActivityTransitionReceiver::class.java)
            .setAction(ActivityTransitionReceiver.ACTION)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, 1001, intent, flags)
    }

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun register(context: Context) {
        if (!hasPermission(context)) return
        val transitions = listOf(
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.RUNNING)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build()
        )
        try {
            ActivityRecognition.getClient(context)
                .requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), pendingIntent(context))
                .addOnSuccessListener { Log.i(TAG, "Run detection registered") }
                .addOnFailureListener { Log.w(TAG, "Run detection failed to register", it) }
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing activity recognition permission", e)
        }
    }

    @SuppressLint("MissingPermission")
    fun unregister(context: Context) {
        try {
            ActivityRecognition.getClient(context).removeActivityTransitionUpdates(pendingIntent(context))
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not unregister", e)
        }
    }

    /** Register or unregister to match the user's setting. Safe to call often. */
    fun sync(context: Context) {
        if (Prefs.autoDetect(context)) register(context) else unregister(context)
    }
}

class ActivityTransitionReceiver : BroadcastReceiver() {
    companion object { const val ACTION = "com.autorun.app.ACTIVITY_TRANSITION" }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val startedRunning = result.transitionEvents.any {
            it.activityType == DetectedActivity.RUNNING &&
                it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
        }
        if (!startedRunning || !Prefs.autoDetect(context)) return
        if (RunState.live.value.phase != LivePhase.IDLE) return

        Log.i(TAG, "Running detected, starting tracker")
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RunTrackingService::class.java).setAction(RunTrackingService.ACTION_START_AUTO)
            )
        } catch (e: Exception) {
            // Android can refuse background starts in rare cases (e.g. missing "Allow all the time").
            Log.w(TAG, "Could not start tracking service", e)
            Notifications.showCouldNotAutoStart(context)
        }
    }
}

/** Activity recognition registrations are cleared on reboot and app update, so re-register. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ActivityDetection.sync(context)
        }
    }
}
