package com.droidmcp.app.a11y

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
import kotlinx.serialization.json.encodeToJsonElement
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DroidAccessibilityService : AccessibilityService(), A11yController {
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
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event?.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            clearNodeCache()
        }
    }

    override fun onInterrupt() = Unit

    override suspend fun execute(command: ActionCommand): ToolResult = withContext(Dispatchers.Main.immediate) {
        when (command) {
            ActionCommand.GetUiTree -> getUiTreeResult()
            is ActionCommand.ClickNode -> clickNode(command.nodeId)
            is ActionCommand.InputText -> inputText(command.nodeId, command.text)
            is ActionCommand.Swipe -> swipe(command.direction)
            is ActionCommand.SystemAction -> performSystemAction(command.action)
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

    private fun traverseAndCollect(node: AccessibilityNodeInfo?, out: MutableList<UiNode>) {
        if (node == null) return
        runCatching {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val visible = rect.width() > 0 && rect.height() > 0 && (node.isVisibleToUser || node.isFocusable || node.isClickable)
            val text = node.text?.toString().orEmpty().trim()
            val desc = node.contentDescription?.toString().orEmpty().trim()
            val classType = node.className?.toString().orEmpty().substringAfterLast('.')
            val meaningful = node.isClickable ||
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

    private suspend fun clickNode(nodeId: String): ToolResult {
        val center = nodeCenterCache[nodeId]
            ?: return ToolResult(success = false, message = "Unknown node_id: $nodeId")
        val ok = dispatchTap(center.x_center.toFloat(), center.y_center.toFloat())
        return if (ok) ToolResult(true, "clicked") else ToolResult(false, "tap failed")
    }

    private suspend fun inputText(nodeId: String, text: String): ToolResult {
        val center = nodeCenterCache[nodeId]
            ?: return ToolResult(success = false, message = "Unknown node_id: $nodeId")

        val tapped = dispatchTap(center.x_center.toFloat(), center.y_center.toFloat())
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

    private suspend fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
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
