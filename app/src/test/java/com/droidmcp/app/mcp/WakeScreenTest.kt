package com.droidmcp.app.mcp

import com.droidmcp.app.service.ScreenPower
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeScreenTest {
    private class Screen(
        override var interactive: Boolean,
        override var locked: Boolean,
        val onWake: Screen.() -> Unit,
    ) : ScreenPower {
        var calls = 0
        override suspend fun wake() {
            calls++
            onWake()
        }
    }

    private fun checkResult(screen: Screen, success: Boolean, attempts: Int) = runBlocking {
        val result = McpToolRegistry.callTool("wake_screen", buildJsonObject {}, screen).toCallToolResult()
        assertEquals(attempts, screen.calls)
        assertEquals(!success, result.isError)
        val payload = checkNotNull(result.structuredContent).jsonObject
        assertEquals(JsonPrimitive(success), payload["success"])
        val data = payload.getValue("data").jsonObject
        assertEquals(JsonPrimitive(screen.interactive), data["screen_on"])
        assertEquals(JsonPrimitive(screen.locked), data["is_locked"])
    }

    @Test
    fun alreadyOnSkipsWake() {
        assertTrue(McpToolRegistry.listTools().any { it.name == "wake_screen" })
        checkResult(Screen(true, false) { error("Unexpected wake") }, true, 0)
        checkResult(Screen(true, true) { error("Unexpected wake") }, true, 0)
    }

    @Test
    fun readsStateAfterWake() {
        checkResult(Screen(false, true) { interactive = true }, true, 1)
        checkResult(Screen(false, true) {
            interactive = true
            locked = false
        }, true, 1)
    }

    @Test
    fun stillOffIsAnError() {
        checkResult(Screen(false, true) {}, false, 1)
    }

    @Test
    fun permissionDeniedIncludesState() {
        checkResult(Screen(false, true) { throw SecurityException("denied") }, false, 1)
    }
}
