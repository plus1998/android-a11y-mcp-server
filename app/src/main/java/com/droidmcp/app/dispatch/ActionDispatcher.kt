package com.droidmcp.app.dispatch

import com.droidmcp.app.a11y.A11yControllerRegistry
import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.ToolResult

object ActionDispatcher {
    suspend fun submit(command: ActionCommand): ToolResult {
        val controller = A11yControllerRegistry.current()
            ?: return ToolResult(success = false, message = "AccessibilityService unavailable")
        return controller.execute(command)
    }
}
