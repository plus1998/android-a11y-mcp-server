package com.droidmcp.app.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ScreenResolution(
    val width: Int,
    val height: Int,
)

@Serializable
data class BoundsCenter(
    val x_center: Int,
    val y_center: Int,
)

@Serializable
data class UiNode(
    val node_id: String,
    val class_type: String,
    val text: String,
    val content_desc: String,
    val clickable: Boolean,
    val long_clickable: Boolean,
    val bounds: BoundsCenter,
)

@Serializable
data class UiTree(
    val screen_resolution: ScreenResolution,
    val current_package: String,
    val nodes: List<UiNode>,
)

@Serializable
data class ToolResult(
    val success: Boolean,
    val message: String,
    val data: JsonElement? = null,
    val pngBase64: String? = null,
)
