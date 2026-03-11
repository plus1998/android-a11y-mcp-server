package com.droidmcp.app.util

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

object PermissionUtils {
    fun isAccessibilityEnabled(context: Context, serviceClassName: String): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()

        val expected = ComponentName(context.packageName, serviceClassName).flattenToString()
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }
}
