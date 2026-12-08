package com.autorun.app

import android.app.Application
import com.autorun.app.tracking.ActivityDetection
import com.autorun.app.tracking.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AutoRunApp : Application() {
    /** Outlives the tracking service so a finished run is always written to the database. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        ActivityDetection.sync(this)
    }
}
