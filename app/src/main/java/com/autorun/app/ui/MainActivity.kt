package com.autorun.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autorun.app.data.RunDatabase

val Accent = Color(0xFFFF5A36)

private val AppColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Color(0xFF4FD1A5),
    background = Color(0xFF101418),
    surface = Color(0xFF101418),
    surfaceVariant = Color(0xFF1C2228),
    onSurfaceVariant = Color(0xFFB8C2CC),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = AppColors) { AppRoot() }
        }
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val dao = remember { RunDatabase.get(context).runDao() }
    val runsFlow = remember { dao.observeAll() }
    val runs by runsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val summaries = remember(runs) { runs.map { it.toSummary() } }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openRunId by rememberSaveable { mutableStateOf<Long?>(null) }

    val openRun = runs.firstOrNull { it.id == openRunId }
    BackHandler(enabled = openRun != null) { openRunId = null }

    Scaffold(
        bottomBar = {
            if (openRun == null) {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0, onClick = { tab = 0 },
                        icon = { Icon(Icons.Filled.PlayArrow, null) }, label = { Text("Run") }
                    )
                    NavigationBarItem(
                        selected = tab == 1, onClick = { tab = 1 },
                        icon = { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("History") }
                    )
                    NavigationBarItem(
                        selected = tab == 2, onClick = { tab = 2 },
                        icon = { Icon(Icons.Filled.Star, null) }, label = { Text("Records") }
                    )
                }
            }
        }
    ) { padding ->
        val mod = Modifier.padding(padding)
        when {
            openRun != null -> RunDetailScreen(openRun, summaries, mod, onBack = { openRunId = null })
            tab == 0 -> RunScreen(runs, summaries, mod, onOpenRun = { openRunId = it })
            tab == 1 -> HistoryScreen(runs, summaries, mod, onOpenRun = { openRunId = it })
            else -> RecordsScreen(summaries, mod, onOpenRun = { openRunId = it })
        }
    }
}
