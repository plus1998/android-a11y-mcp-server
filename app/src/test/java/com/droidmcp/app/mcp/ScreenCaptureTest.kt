package com.droidmcp.app.mcp

import com.droidmcp.app.a11y.A11yController
import com.droidmcp.app.a11y.A11yControllerRegistry
import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.ToolResult
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ScreenCaptureTest {
    @Test
    fun returnsImageContentWithoutDuplicatingPixels() = runBlocking {
        val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        val controller = object : A11yController {
            override suspend fun execute(command: ActionCommand): ToolResult {
                assertEquals(ActionCommand.TakeScreenshot, command)
                return ToolResult(true, "Captured", pngBase64 = png)
            }
        }
        A11yControllerRegistry.register(controller)
        try {
            assertTrue(McpToolRegistry.listTools().any { it.name == "take_screenshot" })
            val result = McpToolRegistry.callTool("take_screenshot", buildJsonObject {}).toCallToolResult()
            val json = McpJson.encodeToJsonElement(result).jsonObject
            val image = json.getValue("content").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive("image"), image["type"])
            assertEquals(JsonPrimitive("image/png"), image["mimeType"])
            assertEquals(JsonPrimitive(png), image["data"])
            assertFalse(json["structuredContent"].toString().contains(png))
        } finally {
            A11yControllerRegistry.unregister(controller)
        }
    }

    @Test
    fun reportsCaptureErrorsAsText() {
        val result = ToolResult(false, "Capture denied").toCallToolResult()
        assertEquals(true, result.isError)
        assertTrue((result.content.single() as TextContent).text.contains("Capture denied"))
    }
}
