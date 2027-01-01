package com.pockide.environment.mcp.catalog;

/**
 * Immutable metadata definition for an entry in the Pocket IDE MCP Marketplace.
 * Strictly distinguishes real MCP servers from native built-in integrations,
 * downloadable AI skills, embedded libraries, and project integrations.
 */
public final class McpCatalogEntry {
    public static final String KIND_REMOTE_HTTP_MCP = "REMOTE_HTTP_MCP";
    public static final String KIND_LOCAL_HTTP_MCP = "LOCAL_HTTP_MCP";
    public static final String KIND_STDIO_MCP = "STDIO_MCP";
    public static final String KIND_WEBSOCKET_MCP = "WEBSOCKET_MCP";
    public static final String KIND_NATIVE_BUILTIN = "NATIVE_BUILTIN";
    public static final String KIND_DOWNLOADABLE_SKILL = "DOWNLOADABLE_SKILL";
    public static final String KIND_EMBEDDED_LIBRARY = "EMBEDDED_LIBRARY";
    public static final String KIND_PROJECT_INTEGRATION = "PROJECT_INTEGRATION";

    public final String id;
    public final String name;
    public final String iconKey;
    public final String description;
    public final String category;
    public final String entryKind;
    public final String repositoryUrl;
    public final String licence;
    public final String installMethod;
    public final String transportType;
    public final String remoteEndpoint;
    public final String localEndpoint;
    public final String defaultCommand;
    public final String[] defaultArgs;
    public final String authRequirement;
    public final String authType;
    public final String[] dependencies;
    public final String supportedPlatforms;
    public final String connectionInstructions;
    public final String[] capabilities;
    public final String limitations;
    public final String estimatedDownloadSize;
    public final String requiredPermissions;
    public final boolean requiresRuntime;
    public final boolean isMcpServer;

    public McpCatalogEntry(
            String id,
            String name,
            String iconKey,
            String description,
            String category,
            String entryKind,
            String repositoryUrl,
            String licence,
            String installMethod,
            String transportType,
            String remoteEndpoint,
            String localEndpoint,
            String defaultCommand,
            String[] defaultArgs,
            String authRequirement,
            String authType,
            String[] dependencies,
            String supportedPlatforms,
            String connectionInstructions,
            String[] capabilities,
            String limitations,
            String estimatedDownloadSize,
            String requiredPermissions,
            boolean requiresRuntime,
            boolean isMcpServer
    ) {
        this.id = id;
        this.name = name;
        this.iconKey = iconKey;
        this.description = description;
        this.category = category;
        this.entryKind = entryKind;
        this.repositoryUrl = repositoryUrl;
        this.licence = licence;
        this.installMethod = installMethod;
        this.transportType = transportType;
        this.remoteEndpoint = remoteEndpoint;
        this.localEndpoint = localEndpoint;
        this.defaultCommand = defaultCommand;
        this.defaultArgs = defaultArgs == null ? new String[0] : defaultArgs;
        this.authRequirement = authRequirement;
        this.authType = authType;
        this.dependencies = dependencies == null ? new String[0] : dependencies;
        this.supportedPlatforms = supportedPlatforms;
        this.connectionInstructions = connectionInstructions;
        this.capabilities = capabilities == null ? new String[0] : capabilities;
        this.limitations = limitations;
        this.estimatedDownloadSize = estimatedDownloadSize;
        this.requiredPermissions = requiredPermissions;
        this.requiresRuntime = requiresRuntime;
        this.isMcpServer = isMcpServer;
    }

    public String entryKindLabel() {
        switch (entryKind) {
            case KIND_REMOTE_HTTP_MCP: return "Remote HTTP MCP";
            case KIND_LOCAL_HTTP_MCP: return "Local HTTP MCP";
            case KIND_STDIO_MCP: return "STDIO MCP";
            case KIND_WEBSOCKET_MCP: return "WebSocket MCP";
            case KIND_NATIVE_BUILTIN: return "Native Built-in";
            case KIND_DOWNLOADABLE_SKILL: return "AI Skill (Not MCP)";
            case KIND_EMBEDDED_LIBRARY: return "Testing Library (Not MCP)";
            case KIND_PROJECT_INTEGRATION: return "Project Integration (Not MCP)";
            default: return entryKind;
        }
    }

    public String preferredEndpoint() {
        if (remoteEndpoint != null && !remoteEndpoint.isEmpty()) return remoteEndpoint;
        if (localEndpoint != null && !localEndpoint.isEmpty()) return localEndpoint;
        return "";
    }
}
