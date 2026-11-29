package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.notifications.ZoyaNotificationHelper
import com.example.overlay.ZoyaOverlayManager
import com.example.ui.ZoyaScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var openNotificationsTrigger by mutableIntStateOf(0)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            Log.i("ZoyaDiagnostic", "All permissions granted.")
        } else {
            Log.w("ZoyaDiagnostic", "Some permissions denied.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        if (intent?.getBooleanExtra(ZoyaNotificationHelper.EXTRA_OPEN_NOTIFICATIONS, false) == true) {
            openNotificationsTrigger++
        }

        setContent {
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ZoyaScreen(openNotificationsTrigger = openNotificationsTrigger)
                }
            }
        }

        // Run notification channel/job setup off the UI thread so first frame commits immediately
        lifecycleScope.launch(Dispatchers.IO) {
            ZoyaNotificationHelper.ensureUpdatesChannel(applicationContext)
            ZoyaNotificationHelper.scheduleBackgroundAnnouncementSync(applicationContext)
        }

        // Launch runtime permission sheet only after MainActivity finishes its initial SurfaceSyncGroup frame
        lifecycleScope.launch {
            delay(450L)
            checkPermissions()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(ZoyaNotificationHelper.EXTRA_OPEN_NOTIFICATIONS, false)) {
            openNotificationsTrigger++
        }
    }

    override fun onStart() {
        super.onStart()
        ZoyaOverlayManager.onAppForegroundChanged(this, inForeground = true)
    }

    override fun onResume() {
        super.onResume()
        ZoyaOverlayManager.onAppForegroundChanged(this, inForeground = true)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            ZoyaOverlayManager.onAppForegroundChanged(this, inForeground = false)
        }
    }

    private fun checkPermissions() {
        if (isFinishing || isDestroyed) return
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }
}
