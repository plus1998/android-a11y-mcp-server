package com.droidmcp.app.a11y

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.droidmcp.app.model.ActionCommand
import com.droidmcp.app.model.BoundsCenter
import com.droidmcp.app.model.NavAction
import com.droidmcp.app.model.ScreenResolution
import com.droidmcp.app.model.SwipeDirection
import com.droidmcp.app.model.ToolResult
import com.droidmcp.app.model.UiNode
import com.droidmcp.app.model.UiTree
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DroidAccessibilityService : AccessibilityService(), A11yController {
    private data class NodeStats(
        val totalNodes: Int,
        val visibleNodes: Int,
        val meaningfulNodes: Int,
        val maxDepth: Int,
    )

    private val idCounter = AtomicInteger(0)
    private val nodeCenterCache = ConcurrentHashMap<String, BoundsCenter>()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    override fun onServiceConnected() {
        super.onServiceConnected()
        A11yControllerRegistry.register(this)
    }

    override fun onDestroy() {
        A11yControllerRegistry.unregister(this)
        clearNodeCache()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            clearNodeCache()
        }
    }

    override fun onInterrupt() = Unit

    override suspend fun execute(command: ActionCommand): ToolResult = withContext(Dispatchers.Main.immediate) {
        when (command) {
            ActionCommand.TakeScreenshot -> captureDisplay()
            ActionCommand.GetUiTree -> getUiTreeResult()
            ActionCommand.DebugWindows -> debugWindowsResult()
            is ActionCommand.LaunchApp -> launchApp(command)
            is ActionCommand.LongPress -> longPress(command)
            is ActionCommand.ClickNode -> clickNode(command.nodeId)
            is ActionCommand.InputText -> inputText(command.nodeId, command.text)
            is ActionCommand.Swipe -> swipe(command.direction)
            is ActionCommand.SystemAction -> performSystemAction(command.action)
        }
    }

    private suspend fun launchApp(command: ActionCommand.LaunchApp): ToolResult = withContext(Dispatchers.IO) {
        try {
            val pm = packageManager
            val target = if (command.byName) {
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val matches = pm.queryIntentActivities(query, 0)
                    .filter { it.loadLabel(pm).toString() == command.target }
                    .map { it.activityInfo.packageName }
                    .distinct()
                when (matches.size) {
                    0 -> return@withContext ToolResult(false, "No launcher app named ${command.target}")
                    1 -> matches.single()
                    else -> return@withContext ToolResult(false, "Multiple matches. Specify package_name: ${matches.joinToString()}")
                }
            } else {
                command.target
            }
            val intent = pm.getLaunchIntentForPackage(target)
                ?: return@withContext ToolResult(false, "No visible launch activity for $target")
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ToolResult(true, "Launch requested for $target")
        } catch (e: ActivityNotFoundException) {
            ToolResult(false, "Launch activity unavailable: ${e.message}")
        } catch (e: SecurityException) {
            ToolResult(false, "Launch denied: ${e.message}")
        }
    }

    private fun getUiTreeResult(): ToolResult {
        val activeRoot = rootInActiveWindow
            ?: return ToolResult(success = false, message = "No active window")

        idCounter.set(0)
        clearNodeCache()

        val extraRoots = mutableListOf<AccessibilityNodeInfo>()
        val nodes = mutableListOf<UiNode>()
        try {
            traverseAndCollect(activeRoot, nodes)

            // Some apps expose UI in non-active accessibility windows.
            if (nodes.isEmpty()) {
                windows.orEmpty().forEach { window ->
                    val root = window.root ?: return@forEach
                    extraRoots += root
                    traverseAndCollect(root, nodes)
                }
            }

            val metrics = screenMetrics(activeRoot)
            val result = UiTree(
                screen_resolution = ScreenResolution(metrics.widthPixels, metrics.heightPixels),
                current_package = activeRoot.packageName?.toString().orEmpty(),
                nodes = nodes,
            )
            return ToolResult(
                success = true,
                message = "ok",
                data = json.encodeToJsonElement(result),
            )
        } finally {
            activeRoot.recycle()
            extraRoots.forEach { it.recycle() }
        }
    }

    private fun screenMetrics(root: AccessibilityNodeInfo? = null): DisplayMetrics {
        val metrics = DisplayMetrics().apply {
            setTo(resources.displayMetrics)
        }
        if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
            return metrics
        }

        // Fallback for edge devices where resource metrics may be unavailable temporarily.
        if (root != null) {
            val rect = Rect()
            root.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                metrics.widthPixels = rect.width()
                metrics.heightPixels = rect.height()
            }
        }
        return metrics
    }

    private fun debugWindowsResult(): ToolResult {
        val activeRoot = rootInActiveWindow
        val allWindows = windows.orEmpty()
        val windowRoots = mutableListOf<AccessibilityNodeInfo>()

        return try {
            val payload = buildJsonObject {
                put("active_package", activeRoot?.packageName?.toString().orEmpty())
                put("window_count", allWindows.size)
                put("windows", buildJsonArray {
                    allWindows.forEachIndexed { index, window ->
                        val root = window.root
                        if (root != null) {
                            windowRoots += root
                        }

                        val bounds = Rect()
                        window.getBoundsInScreen(bounds)
                        val stats = root?.let { collectNodeStats(it) }
                        val sampleTexts = root?.let { collectSampleTexts(it, limit = 8) }.orEmpty()

                        add(buildJsonObject {
                            put("index", index)
                            put("id", window.id)
                            put("type", windowTypeName(window.type))
                            put("layer", window.layer)
                            put("active", window.isActive)
                            put("focused", window.isFocused)
                            put("accessibility_focused", window.isAccessibilityFocused)
                            put("title", window.title?.toString().orEmpty())
                            put("bounds", buildJsonObject {
                                put("left", bounds.left)
                                put("top", bounds.top)
                                put("right", bounds.right)
                                put("bottom", bounds.bottom)
                            })
                            put("has_root", root != null)
                            if (root != null) {
                                put("root_package", root.packageName?.toString().orEmpty())
                                put("root_class", root.className?.toString().orEmpty())
                                put("root_child_count", root.childCount)
                                put("root_visible", root.isVisibleToUser)
                                put("root_clickable", root.isClickable)
                                if (stats != null) {
                                    put("stats", buildJsonObject {
                                        put("total_nodes", stats.totalNodes)
                                        put("visible_nodes", stats.visibleNodes)
                                        put("meaningful_nodes", stats.meaningfulNodes)
                                        put("max_depth", stats.maxDepth)
                                    })
                                }
                                put("sample_texts", buildJsonArray {
                                    sampleTexts.forEach { add(JsonPrimitive(it)) }
                                })
                            }
                        })
                    }
                })
            }
            ToolResult(success = true, message = "ok", data = payload)
        } finally {
            activeRoot?.recycle()
            windowRoots.forEach { it.recycle() }
        }
    }

    private fun windowTypeName(type: Int): String = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "APPLICATION"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "INPUT_METHOD"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "SYSTEM"
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "ACCESSIBILITY_OVERLAY"
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "SPLIT_SCREEN_DIVIDER"
        else -> "UNKNOWN($type)"
    }

    private fun collectNodeStats(root: AccessibilityNodeInfo): NodeStats {
        var totalNodes = 0
        var visibleNodes = 0
        var meaningfulNodes = 0
        var maxDepth = 0

        fun dfs(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null) return
            runCatching {
                totalNodes += 1
                maxDepth = maxDepth.coerceAtLeast(depth)

                val rect = Rect()
                node.getBoundsInScreen(rect)
                val visible = rect.width() > 0 && rect.height() > 0 && (node.isVisibleToUser || node.isFocusable || node.isClickable)
                if (visible) visibleNodes += 1

                val text = node.text?.toString().orEmpty().trim()
                val desc = node.contentDescription?.toString().orEmpty().trim()
                val classType = node.className?.toString().orEmpty().substringAfterLast('.')
                val meaningful = node.isClickable || node.isLongClickable ||
                    node.isFocusable ||
                    node.isEditable ||
                    text.isNotEmpty() ||
                    desc.isNotEmpty() ||
                    classType.contains("TextView") ||
                    classType.contains("EditText") ||
                    classType.contains("Button") ||
                    classType.contains("ImageView")
                if (meaningful) meaningfulNodes += 1
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    dfs(child, depth + 1)
                    child.recycle()
                }
            }
        }

        dfs(root, 0)
        return NodeStats(
            totalNodes = totalNodes,
            visibleNodes = visibleNodes,
            meaningfulNodes = meaningfulNodes,
            maxDepth = maxDepth,
        )
    }

    private fun collectSampleTexts(root: AccessibilityNodeInfo, limit: Int): List<String> {
        val out = mutableListOf<String>()

        fun dfs(node: AccessibilityNodeInfo?) {
            if (node == null || out.size >= limit) return

            runCatching {
                val text = node.text?.toString().orEmpty().trim()
                val desc = node.contentDescription?.toString().orEmpty().trim()
                val classType = node.className?.toString().orEmpty().substringAfterLast('.')

                if (text.isNotEmpty()) out += "text:$text"
                if (desc.isNotEmpty()) out += "desc:$desc"
                if (out.size < limit && text.isEmpty() && desc.isEmpty() && node.isClickable) {
                    out += "clickable:$classType"
                }
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    dfs(child)
                    child.recycle()
                    if (out.size >= limit) return
                }
            }
        }

        dfs(root)
        return out.take(limit)
    }

    private fun traverseAndCollect(node: AccessibilityNodeInfo?, out: MutableList<UiNode>) {
        if (node == null) return
        runCatching {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val visible = rect.width() > 0 && rect.height() > 0 && (node.isVisibleToUser || node.isFocusable || node.isClickable)
            val text = node.text?.toString().orEmpty().trim()
            val desc = node.contentDescription?.toString().orEmpty().trim()
            val classType = node.className?.toString().orEmpty().substringAfterLast('.')
            val meaningful = node.isClickable || node.isLongClickable ||
                node.isFocusable ||
                node.isEditable ||
                text.isNotEmpty() ||
                desc.isNotEmpty() ||
                classType.contains("TextView") ||
                classType.contains("EditText") ||
                classType.contains("Button") ||
                classType.contains("ImageView")

            if (visible && meaningful) {
                val nodeId = "n_${idCounter.incrementAndGet().toString().padStart(3, '0')}"
                val center = BoundsCenter(
                    x_center = rect.centerX().coerceAtLeast(0),
                    y_center = rect.centerY().coerceAtLeast(0),
                )
                nodeCenterCache[nodeId] = center
                out += UiNode(
                    node_id = nodeId,
                    class_type = classType,
                    text = text,
                    content_desc = desc,
                    clickable = node.isClickable,
                    long_clickable = node.isLongClickable,
                    bounds = center,
                )
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                traverseAndCollect(child, out)
                child.recycle()
            }
        }
    }

    private suspend fun longPress(command: ActionCommand.LongPress): ToolResult {
        val center = nodeCenterCache[command.nodeId]
            ?: return ToolResult(false, "Unknown node_id: ${command.nodeId}")
        val duration = command.durationMs ?: maxOf(800L, ViewConfiguration.getLongPressTimeout() + 150L)
        val ok = dispatchPress(center.x_center.toFloat(), center.y_center.toFloat(), duration)
        return if (ok) ToolResult(true, "Long press completed (${duration} ms)")
        else ToolResult(false, "Long press rejected or cancelled")
    }

    private suspend fun clickNode(nodeId: String): ToolResult {
        val center = nodeCenterCache[nodeId]
            ?: return ToolResult(success = false, message = "Unknown node_id: $nodeId")
        val ok = dispatchPress(center.x_center.toFloat(), center.y_center.toFloat())
        return if (ok) ToolResult(true, "clicked") else ToolResult(false, "tap failed")
    }

    private suspend fun inputText(nodeId: String, text: String): ToolResult {
        val center = nodeCenterCache[nodeId]
            ?: return ToolResult(success = false, message = "Unknown node_id: $nodeId")

        val tapped = dispatchPress(center.x_center.toFloat(), center.y_center.toFloat())
        if (!tapped) return ToolResult(false, "focus tap failed")

        val target = findEditableNode(rootInActiveWindow)
            ?: return ToolResult(false, "editable target not found")

        return try {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val success = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (success) ToolResult(true, "text input success") else ToolResult(false, "set text failed")
        } finally {
            target.recycle()
        }
    }

    private suspend fun swipe(direction: SwipeDirection): ToolResult {
        val metrics = screenMetrics()
        if (metrics.widthPixels == 0 || metrics.heightPixels == 0) {
            return ToolResult(false, "screen metrics unavailable")
        }

        val cx = metrics.widthPixels / 2f
        val cy = metrics.heightPixels / 2f
        val dx = metrics.widthPixels / 3f
        val dy = metrics.heightPixels / 3f

        val (sx, sy, ex, ey) = when (direction) {
            SwipeDirection.UP -> floatArrayOf(cx, cy + dy, cx, cy - dy)
            SwipeDirection.DOWN -> floatArrayOf(cx, cy - dy, cx, cy + dy)
            SwipeDirection.LEFT -> floatArrayOf(cx + dx, cy, cx - dx, cy)
            SwipeDirection.RIGHT -> floatArrayOf(cx - dx, cy, cx + dx, cy)
        }

        val ok = dispatchSwipe(sx, sy, ex, ey)
        return if (ok) ToolResult(true, "swiped ${direction.name.lowercase()}")
        else ToolResult(false, "swipe failed")
    }

    private fun performSystemAction(action: NavAction): ToolResult {
        val code = when (action) {
            NavAction.HOME -> GLOBAL_ACTION_HOME
            NavAction.BACK -> GLOBAL_ACTION_BACK
            NavAction.RECENTS -> GLOBAL_ACTION_RECENTS
        }
        val ok = performGlobalAction(code)
        return if (ok) ToolResult(true, "system action ${action.name.lowercase()} executed")
        else ToolResult(false, "system action failed")
    }

    private fun clearNodeCache() {
        nodeCenterCache.clear()
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        val selfCopy = AccessibilityNodeInfo.obtain(node)
        if (selfCopy.isEditable || selfCopy.className?.toString()?.contains("EditText") == true) {
            return selfCopy
        }
        selfCopy.recycle()

        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            val found = findEditableNode(child)
            child?.recycle()
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchPress(x: Float, y: Float, durationMs: Long = 60L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGestureSuspend(gesture)
    }

    private suspend fun dispatchSwipe(sx: Float, sy: Float, ex: Float, ey: Float): Boolean {
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 250))
            .build()
        return dispatchGestureSuspend(gesture)
    }

    private suspend fun dispatchGestureSuspend(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val callback = object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resumeWith(Result.success(true))
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resumeWith(Result.success(false))
                }
            }
            val accepted = dispatchGesture(gesture, callback, null)
            if (!accepted && cont.isActive) cont.resumeWith(Result.success(false))
        }
}
