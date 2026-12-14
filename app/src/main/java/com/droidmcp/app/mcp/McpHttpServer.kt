package com.droidmcp.app.mcp

import com.droidmcp.app.service.ScreenPower
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal class McpHttpServer(
    private val screenPower: ScreenPower,
    private val port: Int = 3000,
) {
    private val mcpServer by lazy { buildMcpServer() }
    private var engine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    fun start() {
        if (engine != null) return
        val started = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(ContentNegotiation) {
                json(McpJson)
            }
            mcpStreamableHttp(path = "/mcp") {
                mcpServer
            }
        }.start(wait = false)
        engine = started
    }

    fun stop() {
        engine?.stop(1_000, 2_000)
        engine = null
    }

    private fun buildMcpServer(): Server {
        val server = Server(
            serverInfo = Implementation(
                name = "droid-mcp-native",
                version = "0.1.0",
            ),
            options = ServerOptions(
                capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = true)),
            ),
        )

        McpToolRegistry.listTools().forEach { tool ->
            val properties = tool.inputSchema["properties"]?.jsonObject ?: JsonObject(emptyMap())
            server.addTool(
                name = tool.name,
                description = tool.description,
                inputSchema = ToolSchema(
                    properties = properties,
                    required = tool.inputSchema["required"]?.jsonArray?.map { it.jsonPrimitive.content },
                ),
            ) { request ->
                val args = request.arguments ?: JsonObject(emptyMap())
                val result = McpToolRegistry.callTool(tool.name, args, screenPower)
                result.toCallToolResult()
            }
        }
        return server
    }
}

internal fun com.droidmcp.app.model.ToolResult.toCallToolResult(): CallToolResult {
    val payload = buildJsonObject {
        put("success", success)
        put("message", message)
        data?.let { put("data", it) }
    }
    return CallToolResult(
        content = if (success && pngBase64 != null) {
            listOf(ImageContent(data = pngBase64, mimeType = "image/png"))
        } else {
            listOf(TextContent(text = payload.toString()))
        },
        isError = !this.success,
        structuredContent = payload,
    )
}
