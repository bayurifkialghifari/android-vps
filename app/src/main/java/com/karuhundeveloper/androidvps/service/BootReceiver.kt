package com.karuhundeveloper.androidvps.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.karuhundeveloper.androidvps.AndroidVpsApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext as? AndroidVpsApp ?: return
        val controller = app.controller
        val settings = controller.settings
        val shouldRestore = settings.autoStartOnBoot && (
            settings.serverDesiredRunning ||
                (settings.tunnelDesiredRunning && controller.token().isNotBlank())
            )
        if (shouldRestore) {
            ServerService.start(context, ServerService.ACTION_RESTORE)
        }
    }
}
