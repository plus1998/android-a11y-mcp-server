package com.droidmcp.app.mcp

import com.droidmcp.app.a11y.A11yController
import com.droidmcp.app.a11y.A11yControllerRegistry
import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.ToolResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class LaunchAppTest {
    private suspend fun launch(args: String) =
        McpToolRegistry.callTool("launch_app", Json.parseToJsonElement(args).jsonObject)

    @Test
    fun validatesAndDispatchesTargets() = runBlocking {
        val commands = mutableListOf<ActionCommand>()
        val controller = object : A11yController {
            override suspend fun execute(command: ActionCommand): ToolResult {
                commands.add(command)
                return ToolResult(true, "requested")
            }
        }
        A11yControllerRegistry.register(controller)
        try {
            assertTrue(McpToolRegistry.listTools().any { it.name == "launch_app" })
            assertFalse(launch("{}").success)
            assertFalse(launch("""{"app_name":" "}""").success)
            assertFalse(launch("""{"package_name":123}""").success)
            assertFalse(launch("""{"app_name":"设置","package_name":"com.android.settings"}""").success)
            assertTrue(launch("""{"app_name":" 设置 "}""").success)
            assertTrue(launch("""{"package_name":"com.android.settings"}""").success)
            assertEquals(
                listOf(
                    ActionCommand.LaunchApp("设置", byName = true),
                    ActionCommand.LaunchApp("com.android.settings", byName = false),
                ),
                commands,
            )
        } finally {
            A11yControllerRegistry.unregister(controller)
        }
    }
}
