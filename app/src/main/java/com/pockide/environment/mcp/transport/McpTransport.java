package com.pockide.environment.mcp.transport;

import org.json.JSONObject;

import java.util.List;

/**
 * Modular transport abstraction for MCP (Model Context Protocol).
 * Implementations: StreamableHttpMcpTransport, SseMcpTransport, WebSocketMcpTransport, StdioMcpTransport.
 */
public interface McpTransport {
    String transportId();

    McpProtocol.InitializeResult initialize(McpCancellationToken token) throws Exception;

    void notifyInitialized(McpCancellationToken token);

    List<McpProtocol.ToolInfo> listTools(McpCancellationToken token) throws Exception;

    int listResourcesCount(McpCancellationToken token);

    int listPromptsCount(McpCancellationToken token);

    default List<McpProtocol.ResourceInfo> listResources(McpCancellationToken token) throws Exception {
        return java.util.Collections.emptyList();
    }

    default String readResource(String uri, McpCancellationToken token) throws Exception {
        throw new McpProtocol.McpException("Resources are not supported by this transport.");
    }

    default List<McpProtocol.PromptInfo> listPrompts(McpCancellationToken token) throws Exception {
        return java.util.Collections.emptyList();
    }

    default String getPrompt(String name, JSONObject arguments, McpCancellationToken token) throws Exception {
        throw new McpProtocol.McpException("Prompts are not supported by this transport.");
    }

    String callTool(String toolName, JSONObject arguments, McpCancellationToken token) throws Exception;

    boolean ping(McpCancellationToken token);

    String getSessionId();

    String getProtocolVersion();

    void close();
}
