package com.droidmcp.app.mcp

import com.droidmcp.app.service.ScreenPower
import com.droidmcp.app.service.wakeScreen
import com.droidmcp.app.dispatch.ActionDispatcher
import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.NavAction
import com.droidmcp.app.model.SwipeDirection
import com.droidmcp.app.model.ToolResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

data class ToolSpec(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

object McpToolRegistry {
    private const val MIN_PRESS_MS = 500L
    private const val MAX_PRESS_MS = 10_000L

    private val tools = listOf(
        ToolSpec(
            name = "wake_screen",
            description = "Wake the display without unlocking it. Returns data.screen_on and data.is_locked.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", JsonObject(emptyMap()))
            },
        ),
        ToolSpec(
            name = "take_screenshot",
            description = "Capture the default Android display as a PNG image. Requires Android 11 or newer.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", JsonObject(emptyMap()))
            },
        ),
        ToolSpec(
            name = "get_ui_tree",
            description = "Capture current Android UI tree and return pruned interactive nodes.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", JsonObject(emptyMap()))
            },
        ),
        ToolSpec(
            name = "debug_windows",
            description = "Inspect accessibility windows and root-node stats for troubleshooting missing UI trees.",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", JsonObject(emptyMap()))
            },
        ),
        ToolSpec(
            name = "click_node",
            description = "Tap the node returned by get_ui_tree using node_id.",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("node_id") { put("type", "string") }
                }
                put("required", JsonArray(listOf(JsonPrimitive("node_id"))))
            },
        ),
        ToolSpec(
            name = "long_press",
            description = "Hold the center of a node from get_ui_tree. Omit duration_ms for a system-aware long press.",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("node_id") { put("type", "string") }
                    putJsonObject("duration_ms") {
                        put("type", "integer")
                        put("minimum", MIN_PRESS_MS)
                        put("maximum", MAX_PRESS_MS)
                    }
                }
                put("required", JsonArray(listOf(JsonPrimitive("node_id"))))
            },
        ),
        ToolSpec(
            name = "input_text",
            description = "Click editable node and input provided text.",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("node_id") { put("type", "string") }
                    putJsonObject("text") { put("type", "string") }
                }
                put("required", JsonArray(listOf(JsonPrimitive("node_id"), JsonPrimitive("text"))))
            },
        ),
        ToolSpec(
            name = "swipe",
            description = "Swipe from screen center by direction.",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("direction") {
                        put("type", "string")
                        put("enum", JsonArray(listOf(
                            JsonPrimitive("up"), JsonPrimitive("down"), JsonPrimitive("left"), JsonPrimitive("right")
                        )))
                    }
                }
                put("required", JsonArray(listOf(JsonPrimitive("direction"))))
            },
        ),
        ToolSpec(
            name = "launch_app",
            description = "Request app launch by exactly one of package_name or exact launcher app_name. Verify foreground with get_ui_tree.",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("package_name") { put("type", "string") }
                    putJsonObject("app_name") { put("type", "string") }
                }
            },
        ),
        ToolSpec(
            name = "system_action",
            description = "Trigger Android system navigation action.",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("action") {
                        put("type", "string")
                        put("enum", JsonArray(listOf(
                            JsonPrimitive("home"), JsonPrimitive("back"), JsonPrimitive("recents")
                        )))
                    }
                }
                put("required", JsonArray(listOf(JsonPrimitive("action"))))
            },
        ),
    )

    fun listTools(): List<ToolSpec> = tools

    internal suspend fun callTool(
        name: String,
        arguments: JsonObject,
        screenPower: ScreenPower? = null,
    ): ToolResult {
        return when (name) {
            "wake_screen" -> screenPower?.wakeScreen() ?: ToolResult(false, "Power service unavailable")
            "launch_app" -> {
                val key = arguments.keys.singleOrNull()
                if (key != "package_name" && key != "app_name") {
                    return ToolResult(false, "Provide exactly one of package_name or app_name")
                }
                val value = arguments[key] as? JsonPrimitive
                if (value == null || !value.isString || value.content.isBlank()) {
                    return ToolResult(false, "$key must be a non-empty string")
                }
                ActionDispatcher.submit(ActionCommand.LaunchApp(value.content.trim(), byName = key == "app_name"))
            }
            "take_screenshot" -> ActionDispatcher.submit(ActionCommand.TakeScreenshot)
            "get_ui_tree" -> ActionDispatcher.submit(ActionCommand.GetUiTree)
            "debug_windows" -> ActionDispatcher.submit(ActionCommand.DebugWindows)
            "click_node" -> {
                val nodeId = arguments["node_id"]?.jsonPrimitive?.contentOrNull
                if (nodeId.isNullOrBlank()) ToolResult(false, "missing node_id")
                else ActionDispatcher.submit(ActionCommand.ClickNode(nodeId))
            }
            "long_press" -> {
                val id = arguments["node_id"] as? JsonPrimitive
                if (id == null || !id.isString || id.content.isBlank()) {
                    return ToolResult(false, "node_id must be a non-empty string")
                }
                val duration = arguments["duration_ms"]?.let { value ->
                    val ms = (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toLongOrNull()
                    if (ms == null || ms !in MIN_PRESS_MS..MAX_PRESS_MS) {
                        return ToolResult(false, "duration_ms must be an integer from $MIN_PRESS_MS to $MAX_PRESS_MS")
                    }
                    ms
                }
                ActionDispatcher.submit(ActionCommand.LongPress(id.content.trim(), duration))
            }
            "input_text" -> {
                val nodeId = arguments["node_id"]?.jsonPrimitive?.contentOrNull
                val text = arguments["text"]?.jsonPrimitive?.contentOrNull
                if (nodeId.isNullOrBlank() || text == null) ToolResult(false, "missing node_id or text")
                else ActionDispatcher.submit(ActionCommand.InputText(nodeId, text))
            }
            "swipe" -> {
                val directionRaw = arguments["direction"]?.jsonPrimitive?.contentOrNull
                val direction = when (directionRaw?.lowercase()) {
                    "up" -> SwipeDirection.UP
                    "down" -> SwipeDirection.DOWN
                    "left" -> SwipeDirection.LEFT
                    "right" -> SwipeDirection.RIGHT
                    else -> null
                }
                if (direction == null) ToolResult(false, "invalid direction")
                else ActionDispatcher.submit(ActionCommand.Swipe(direction))
            }
            "system_action" -> {
                val actionRaw = arguments["action"]?.jsonPrimitive?.contentOrNull
                val action = when (actionRaw?.lowercase()) {
                    "home" -> NavAction.HOME
                    "back" -> NavAction.BACK
                    "recents" -> NavAction.RECENTS
                    else -> null
                }
                if (action == null) ToolResult(false, "invalid action")
                else ActionDispatcher.submit(ActionCommand.SystemAction(action))
            }
            else -> ToolResult(false, "unknown tool: $name")
        }
    }

    fun toolsAsJsonArray(): JsonArray = buildJsonArray {
        for (tool in tools) {
            add(buildJsonObject {
                put("name", tool.name)
                put("description", tool.description)
                put("inputSchema", tool.inputSchema)
            })
        }
    }
}
