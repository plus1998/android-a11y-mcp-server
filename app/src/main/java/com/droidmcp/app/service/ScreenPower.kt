package com.droidmcp.app.service

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import com.droidmcp.app.model.ToolResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal interface ScreenPower {
    val interactive: Boolean
    val locked: Boolean
    suspend fun wake()
}

internal suspend fun ScreenPower.wakeScreen(): ToolResult {
    val wasOn = interactive
    val failure = try {
        if (!wasOn) wake()
        null
    } catch (e: SecurityException) {
        "Screen wake denied: ${e.message}"
    }
    val on = interactive
    val message = when {
        failure != null -> failure
        !on -> "Display is still off"
        wasOn -> "Display already on"
        else -> "Display awakened"
    }
    return ToolResult(on && failure == null, message, buildJsonObject {
        put("screen_on", on)
        put("is_locked", locked)
    })
}

internal class AndroidScreenPower(context: Context) : ScreenPower {
    private val power = checkNotNull(context.getSystemService(PowerManager::class.java))
    private val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))

    override val interactive get() = power.isInteractive
    override val locked get() = keyguard.isKeyguardLocked || keyguard.isDeviceLocked

    @Suppress("DEPRECATION")
    override suspend fun wake() {
        val lock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "DroidMcp:WakeScreen",
        )
        lock.setReferenceCounted(false)
        try {
            lock.acquire(3_000L)
            withTimeoutOrNull(2_000L) {
                while (!interactive) delay(50)
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }
}
