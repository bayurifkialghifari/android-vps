package com.karuhundeveloper.androidvps.service

import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.karuhundeveloper.androidvps.AndroidVpsApp
import com.karuhundeveloper.androidvps.MainActivity
import com.karuhundeveloper.androidvps.R
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.core.SvcStatus
import com.karuhundeveloper.androidvps.ui.statusLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the proot processes and the tunnel alive while the screen is off. */
class ServerService : Service() {

    companion object {
        const val ACTION_START = "com.karuhundeveloper.androidvps.action.START"
        const val ACTION_RESTORE = "com.karuhundeveloper.androidvps.action.RESTORE"
        private const val TAG = "ServerService"
        private const val CHANNEL = "server"
        private const val NOTIFICATION_ID = 42
        private const val RESTART_REQUEST_CODE = 43

        fun start(ctx: Context, action: String = ACTION_START) {
            val intent = Intent(ctx, ServerService::class.java).setAction(action)
            try {
                ContextCompat.startForegroundService(ctx, intent)
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException starting foreground service ($action)", e)
            } catch (e: IllegalStateException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    Log.w(TAG, "Foreground service start not allowed ($action)", e)
                } else {
                    Log.w(TAG, "IllegalStateException starting foreground service ($action)", e)
                }
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ServerService::class.java))
        }
    }

    private lateinit var controller: ServerController
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        controller = (application as AndroidVpsApp).controller
        createChannel()
        startForegroundCompat(buildNotification(controller.state.value))

        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AndroidVPS:server").apply {
            setReferenceCounted(false)
            acquire()
        }
        val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
            .createWifiLock(wifiMode, "AndroidVPS:wifi")
            .apply {
                setReferenceCounted(false)
                acquire()
            }

        connectivityManager = getSystemService(ConnectivityManager::class.java)
        val networkRequest = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                controller.onNetworkAvailable()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                controller.onNetworkAvailable()
            }
        }
        networkCallback = callback
        runCatching {
            connectivityManager?.registerNetworkCallback(networkRequest, callback)
        }.onFailure {
            Log.w(TAG, "Failed to register network callback", it)
            networkCallback = null
        }

        collector = scope.launch {
            controller.state.collect { state ->
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_RESTORE) {
            controller.restoreIfDesired()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (controller.shouldKeepAlive()) {
            start(applicationContext, ACTION_RESTORE)
            val power = getSystemService(PowerManager::class.java)
            if (power?.isIgnoringBatteryOptimizations(packageName) == true) {
                val alarmManager = getSystemService(AlarmManager::class.java)
                if (alarmManager != null) {
                    val restoreIntent = Intent(applicationContext, ServerService::class.java)
                        .setAction(ACTION_RESTORE)
                    val pending = PendingIntent.getForegroundService(
                        applicationContext,
                        RESTART_REQUEST_CODE,
                        restoreIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    runCatching {
                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            SystemClock.elapsedRealtime() + 2_000L,
                            pending,
                        )
                    }.onFailure {
                        Log.w(TAG, "Failed to schedule task-removed restart alarm", it)
                    }
                }
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        networkCallback?.let { callback ->
            runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
            networkCallback = null
        }
        collector?.cancel()
        scope.cancel()
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: ServerState): Notification {
        val tunnelSvc = state.services.firstOrNull { it.id == "tunnel" }
        val running = state.services.count { it.status == SvcStatus.RUNNING }
        val total = state.services.size
        val text = when {
            !state.running && state.tunnelRunning ->
                "Cloudflare Tunnel · ${tunnelSvc?.message ?: statusLabel(tunnelSvc?.status ?: SvcStatus.STARTING)}"
            state.services.isEmpty() -> "Server is running"
            running == 0 -> "Starting services…"
            else -> "$running of $total services running"
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_server)
            .setContentTitle("AndroidVPS")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
