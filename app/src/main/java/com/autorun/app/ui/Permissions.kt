package com.autorun.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

data class PermStatus(
    val location: Boolean,
    val activity: Boolean,
    val notifications: Boolean,
    val background: Boolean,
    val battery: Boolean,
) {
    val allGood get() = location && activity && notifications && background && battery
}

private fun granted(c: Context, p: String) =
    ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

fun readPerms(c: Context) = PermStatus(
    location = granted(c, Manifest.permission.ACCESS_FINE_LOCATION),
    activity = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(c, Manifest.permission.ACTIVITY_RECOGNITION),
    notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(c, Manifest.permission.POST_NOTIFICATIONS),
    background = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION),
    battery = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName),
)

/** Step-by-step setup card. Android requires background location to be asked for separately, last. */
@SuppressLint("BatteryLife")
@Composable
fun PermissionCard(perms: PermStatus, onChanged: () -> Unit) {
    val context = LocalContext.current
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onChanged() }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onChanged() }

    fun openAppSettings() {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Finish setup", style = MaterialTheme.typography.titleMedium)
            Text(
                "AutoRun needs these so it can notice runs on its own, even with the app closed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermRow("1. Location (GPS distance)", perms.location) {
                multi.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                PermRow("2. Physical activity (detects running)", perms.activity) {
                    single.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermRow("3. Notifications (run summaries)", perms.notifications) {
                    single.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                PermRow(
                    "4. Location \"Allow all the time\" (start runs with app closed)",
                    perms.background,
                    enabled = perms.location
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) openAppSettings()
                    else single.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            }
            PermRow("5. Ignore battery optimisation (stops Android killing it)", perms.battery) {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                )
            }
            if (!perms.background && perms.location && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Text(
                    "For step 4: open Permissions > Location and choose \"Allow all the time\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermRow(label: String, done: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(8.dp))
        if (done) {
            Text("Done", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge)
        } else {
            FilledTonalButton(onClick = onClick, enabled = enabled) { Text("Allow") }
        }
    }
}
