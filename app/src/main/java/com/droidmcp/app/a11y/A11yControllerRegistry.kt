package com.droidmcp.app.a11y

import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.ToolResult

interface A11yController {
    suspend fun execute(command: ActionCommand): ToolResult
}

object A11yControllerRegistry {
    @Volatile
    private var controller: A11yController? = null

    fun register(value: A11yController) {
        controller = value
    }

    fun unregister(value: A11yController) {
        if (controller === value) controller = null
    }

    fun current(): A11yController? = controller
}
