package com.droidmcp.app.a11y

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import android.view.Display
import com.droidmcp.app.model.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

internal suspend fun AccessibilityService.captureDisplay(): ToolResult {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        return ToolResult(false, "Screenshots require Android 11 or newer")
    }
    return suspendCancellableCoroutine { continuation ->
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                val response = try {
                    result.hardwareBuffer.use { buffer ->
                        if (!continuation.isActive) return
                        val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                            ?: error("Cannot wrap screenshot buffer")
                        val bitmap = try {
                            hardware.copy(Bitmap.Config.ARGB_8888, false)
                                ?: error("Cannot copy screenshot pixels")
                        } finally {
                            hardware.recycle()
                        }
                        try {
                            val output = ByteArrayOutputStream()
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoding failed" }
                            ToolResult(true, "Screenshot captured", pngBase64 = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                        } finally {
                            bitmap.recycle()
                        }
                    }
                } catch (e: RuntimeException) {
                    ToolResult(false, "Screenshot processing failed: ${e.message}")
                }
                continuation.resume(response)
            }

            override fun onFailure(errorCode: Int) {
                val reason = when (errorCode) {
                    AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Capture requested too soon. Retry later"
                    AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "Accessibility access denied"
                    AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "Invalid display"
                    AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "Android internal error"
                    else -> "Android error $errorCode"
                }
                continuation.resume(ToolResult(false, "Screenshot failed: $reason"))
            }
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, Dispatchers.Default.asExecutor(), callback)
        } catch (e: SecurityException) {
            continuation.resume(ToolResult(false, "Screenshot denied: ${e.message}"))
        }
    }
}
