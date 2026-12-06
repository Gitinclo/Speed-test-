package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.data.ai.configureAppCheck
import com.example.ui.PulseNetApp
import com.example.ui.theme.PulseNetTheme
import com.example.worker.ScheduledSpeedWorker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val openHistory = intent?.getBooleanExtra(ScheduledSpeedWorker.EXTRA_OPEN_HISTORY, false) == true
        val appContainer = (application as PulseNetApplication).container

        setContent {
            PulseNetTheme {
                PulseNetApp(
                    appContainer = appContainer,
                    openHistoryInitially = openHistory
                )
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching {
            (application as? PulseNetApplication)?.container?.memoryAndStorageOptimizer?.onTrimMemory(level)
        }
    }
}
