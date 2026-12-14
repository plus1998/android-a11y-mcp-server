package com.droidmcp.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.droidmcp.app.R
import com.droidmcp.app.mcp.McpHttpServer

class McpForegroundService : Service() {
    private var server: McpHttpServer? = null

    private var cpuLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Suppress("DEPRECATION", "WakelockTimeout")
    private fun acquireLocks() {
        val power = checkNotNull(getSystemService(PowerManager::class.java))
        val cpu = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DroidMcp:Server")
        // Both locks follow the foreground service lifetime, including startup rollback.
        cpuLock = cpu
        cpu.acquire()
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        if (wifi == null) {
            Log.w("DroidMcp", "Wi-Fi service unavailable, only CPU lock held")
            return
        }
        val network = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL, "DroidMcp:Network")
        wifiLock = network
        network.acquire()
    }

    private fun releaseLocks() {
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
            .onSuccess { wifiLock = null }
            .onFailure { Log.e("DroidMcp", "Wi-Fi lock release failed", it) }
        runCatching { cpuLock?.let { if (it.isHeld) it.release() } }
            .onSuccess { cpuLock = null }
            .onFailure { Log.e("DroidMcp", "CPU lock release failed", it) }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Starting MCP server"))

        runCatching {
            acquireLocks()
            server = McpHttpServer(AndroidScreenPower(applicationContext)).also { it.start() }
            ServerRuntimeState.markRunning()
            startForeground(NOTIFICATION_ID, buildNotification("MCP server running on :3000"))
        }.onFailure {
            releaseLocks()
            ServerRuntimeState.markError(it.message ?: "Server start failed")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            server?.stop()
            if (ServerRuntimeState.state.value.running) ServerRuntimeState.markStopped()
        } catch (e: Exception) {
            ServerRuntimeState.markError(e.message ?: "Server stop failed")
        } finally {
            server = null
            releaseLocks()
            super.onDestroy()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Droid MCP Server",
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(content: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Droid MCP")
            .setContentText(content)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "droid_mcp_server"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.droidmcp.app.service.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, McpForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, McpForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
