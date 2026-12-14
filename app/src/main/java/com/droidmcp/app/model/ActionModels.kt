package com.droidmcp.app.model

sealed interface ActionCommand {
    data object TakeScreenshot : ActionCommand
    data object GetUiTree : ActionCommand
    data object DebugWindows : ActionCommand
    data class LaunchApp(val target: String, val byName: Boolean) : ActionCommand
    data class LongPress(val nodeId: String, val durationMs: Long? = null) : ActionCommand
    data class ClickNode(val nodeId: String) : ActionCommand
    data class InputText(val nodeId: String, val text: String) : ActionCommand
    data class Swipe(val direction: SwipeDirection) : ActionCommand
    data class SystemAction(val action: NavAction) : ActionCommand
}

enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }

enum class NavAction { HOME, BACK, RECENTS }
