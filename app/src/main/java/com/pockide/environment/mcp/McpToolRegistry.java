package com.pockide.environment.mcp;

import android.content.Context;

import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.db.McpToolPermissionEntity;
import com.pockide.environment.mcp.security.McpSecurityPolicy;
import com.pockide.environment.mcp.transport.McpCancellationToken;
import com.pockide.environment.mcp.transport.McpProtocol;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Unified AI Assistant tool registry.
 * Dynamically exposes ONLY enabled servers' explicitly user-approved tools (both remote MCP
 * and offline native built-in UI/UX tools). Never auto-exposes disabled or unapproved tools.
 */
public final class McpToolRegistry {
    public interface ApprovalCallback {
        boolean confirmDestructiveTool(String serverName, String toolName, String argsPreview);
    }

    public static final class RegisteredTool {
        public final String agentToolName;
        public final String serverId;
        public final String serverName;
        public final String toolName;
        public final String description;
        public final String inputSchemaJson;
        public final boolean builtin;
        public final boolean destructiveHint;
        public final boolean requireConfirmation;

        RegisteredTool(String agentToolName, String serverId, String serverName, String toolName,
                       String description, String inputSchemaJson, boolean builtin,
                       boolean destructiveHint, boolean requireConfirmation) {
            this.agentToolName = agentToolName;
            this.serverId = serverId;
            this.serverName = serverName;
            this.toolName = toolName;
            this.description = description;
            this.inputSchemaJson = inputSchemaJson;
            this.builtin = builtin;
            this.destructiveHint = destructiveHint;
            this.requireConfirmation = requireConfirmation;
        }
    }

    private McpToolRegistry() {}

    public static List<RegisteredTool> listApprovedTools(Context ctx) {
        ArrayList<RegisteredTool> out = new ArrayList<RegisteredTool>();
        if (ctx == null) return out;
        McpRepository repo = McpRepository.get(ctx);
        repo.ensureInitializedSync();

        Map<String, McpServerEntity> enabledServers = new HashMap<String, McpServerEntity>();
        for (McpServerEntity s : repo.database().serverDao().getEnabled()) {
            enabledServers.put(s.id, s);
        }
        for (McpToolPermissionEntity p : repo.database().toolPermissionDao().getAllEnabled()) {
            McpServerEntity srv = enabledServers.get(p.serverId);
            if (srv == null) continue;
            boolean isBuiltin = BuiltinUiUxTools.SERVER_ID.equals(srv.id);
            String slug = makeAgentToolName(isBuiltin ? "uiux" : srv.displayName, p.toolName);
            out.add(new RegisteredTool(
                    slug,
                    srv.id,
                    srv.displayName,
                    p.toolName,
                    p.description,
                    p.inputSchemaJson,
                    isBuiltin,
                    p.destructiveHint,
                    p.requireConfirmation
            ));
        }
        return out;
    }

    public static void appendApprovedToolSchemas(Context ctx, JSONArray toolsArray) {
        for (RegisteredTool t : listApprovedTools(ctx)) {
            try {
                JSONObject fn = new JSONObject();
                fn.put("name", t.agentToolName);
                String prefix = t.builtin ? "[Built-in UI/UX] " : "[MCP: " + t.serverName + "] ";
                fn.put("description", prefix + (t.description.isEmpty() ? t.toolName : t.description));
                fn.put("parameters", McpProtocol.sanitizeSchema(new JSONObject(t.inputSchemaJson)));
                toolsArray.put(new JSONObject().put("type", "function").put("function", fn));
            } catch (Exception ignored) {}
        }
    }

    public static RegisteredTool findByAgentName(Context ctx, String agentToolName) {
        if (ctx == null || agentToolName == null) return null;
        for (RegisteredTool t : listApprovedTools(ctx)) {
            if (t.agentToolName.equals(agentToolName)) return t;
        }
        return null;
    }

    public static String invokeApproved(Context ctx, String agentToolName, JSONObject args,
                                        McpCancellationToken token, ApprovalCallback approval) {
        RegisteredTool rt = findByAgentName(ctx, agentToolName);
        if (rt == null) {
            return "Error: Tool '" + agentToolName + "' is disabled, unapproved, or its MCP server is disconnected.";
        }
        if (token != null && token.isCancelled()) {
            return "Cancelled before executing " + rt.toolName + ".";
        }
        if (rt.requireConfirmation && approval != null) {
            String preview = args == null ? "{}" : args.toString();
            if (preview.length() > 400) preview = preview.substring(0, 400) + "…";
            boolean ok = approval.confirmDestructiveTool(rt.serverName, rt.toolName, preview);
            if (!ok) {
                return "User declined execution of " + rt.toolName + ".";
            }
        }
        try {
            String result = McpRepository.get(ctx).callToolSync(rt.serverId, rt.toolName, args, token);
            return McpSecurityPolicy.sanitizeAiOutput(result);
        } catch (Exception e) {
            return "Error invoking " + rt.toolName + ": " + e.getMessage();
        }
    }

    public static String makeAgentToolName(String serverName, String toolName) {
        String sSlug = slug(serverName, 16);
        String tSlug = slug(toolName, 38);
        String full = "mcp__" + sSlug + "__" + tSlug;
        return full.length() > 64 ? full.substring(0, 64) : full;
    }

    private static String slug(String raw, int max) {
        StringBuilder sb = new StringBuilder();
        String s = raw == null ? "mcp" : raw;
        for (int i = 0; i < s.length() && sb.length() < max; i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.length() == 0 ? "mcp" : sb.toString();
    }
}
