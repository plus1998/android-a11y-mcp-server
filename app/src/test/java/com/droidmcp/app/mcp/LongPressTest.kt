package com.droidmcp.app.mcp

import com.droidmcp.app.a11y.A11yController
import com.droidmcp.app.a11y.A11yControllerRegistry
import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.ToolResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class LongPressTest : A11yController {
    private val commands = mutableListOf<ActionCommand>()

    @Before fun register() = A11yControllerRegistry.register(this)
    @After fun unregister() = A11yControllerRegistry.unregister(this)

    override suspend fun execute(command: ActionCommand): ToolResult {
        commands.add(command)
        return ToolResult(true, "completed")
    }

    private suspend fun press(args: String) =
        McpToolRegistry.callTool("long_press", Json.parseToJsonElement(args).jsonObject)

    @Test
    fun onlyNodeIdIsRequired() = runBlocking {
        val schema = McpToolRegistry.listTools().single { it.name == "long_press" }.inputSchema
        assertEquals(Json.parseToJsonElement("""["node_id"]"""), schema["required"])
        assertTrue(press("""{"node_id":"n_001"}""").success)
        assertEquals(ActionCommand.LongPress("n_001"), commands.single())
    }

    @Test
    fun passesExplicitDurationIncludingLimits() = runBlocking {
        for (duration in listOf(500L, 1200L, 10000L)) {
            assertTrue(press("""{"node_id":"n_003","duration_ms":$duration}""").success)
            assertEquals(ActionCommand.LongPress("n_003", duration), commands.last())
        }
    }

    @Test
    fun invalidArgumentsNeverDispatchGestures() = runBlocking {
        for (args in listOf("{}", """{"node_id":" "}""", """{"node_id":123}""", """{"node_id":[]}""")) {
            assertFalse(press(args).success)
        }
        for (value in listOf("499", "10001", "800.5", "null", "\"800\"", "true", "{}")) {
            assertFalse(press("""{"node_id":"n_001","duration_ms":$value}""").success)
        }
        assertTrue(commands.isEmpty())
    }
}
