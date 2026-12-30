package com.karuhundeveloper.androidvps

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.ui.AppRoot
import com.karuhundeveloper.androidvps.ui.theme.AndroidVpsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val controller = (application as AndroidVpsApp).controller
        setContent {
            AndroidVpsTheme {
                AppRoot(controller)
            }
        }
        handleIntent(intent, controller)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, (application as AndroidVpsApp).controller)
    }

    /** Test hooks used from adb; a normal launch carries no extras. */
    private fun handleIntent(intent: Intent?, controller: ServerController) {
        if (intent == null) return
        val autoInstall = intent.getBooleanExtra("autoInstall", false)
        val autoStack = intent.getBooleanExtra("autoStack", false)
        val autoStart = intent.getBooleanExtra("autoStart", false)
        if (autoInstall) controller.installRootfs()
        if (autoStack) {
            controller.installStack(intent.getBooleanExtra("maria", false))
        }
        if (autoStart) {
            controller.startAll()
            return
        }
        if (!autoInstall && !autoStack) {
            val state = controller.state.value
            val settings = controller.settings
            val needsServerRestore =
                !state.running && settings.serverDesiredRunning && controller.rootfs.installed
            val needsTunnelRestore =
                !state.tunnelRunning &&
                    controller.token().isNotBlank() &&
                    (settings.tunnelDesiredRunning || settings.tunnelAutoStart)
            if (needsServerRestore || needsTunnelRestore) {
                controller.restoreIfDesired()
            }
        }
    }
}
