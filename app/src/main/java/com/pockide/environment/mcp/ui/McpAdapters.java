package com.pockide.environment.mcp.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.pockide.environment.R;
import com.pockide.environment.databinding.McpItemDiagnosticBinding;
import com.pockide.environment.databinding.McpItemMarketplaceBinding;
import com.pockide.environment.databinding.McpItemServerBinding;
import com.pockide.environment.databinding.McpItemToolBinding;
import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.db.McpDiagnosticEntity;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.db.McpToolPermissionEntity;
import com.pockide.environment.mcp.security.McpRedactor;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Java RecyclerView adapters using ViewBinding for MCP Manager lists.
 */
final class McpAdapters {
    private McpAdapters() {}

    static final class MarketplaceAdapter extends RecyclerView.Adapter<MarketplaceAdapter.VH> {
        interface Listener { void onClick(McpCatalogEntry entry); }
        private final List<McpCatalogEntry> items = new ArrayList<McpCatalogEntry>();
        private final Map<String, McpServerEntity> installedByCatalog = new HashMap<String, McpServerEntity>();
        private final Listener listener;

        MarketplaceAdapter(Listener listener) { this.listener = listener; }

        void submit(List<McpCatalogEntry> entries, List<McpServerEntity> installed) {
            items.clear();
            items.addAll(entries);
            installedByCatalog.clear();
            for (McpServerEntity s : installed) {
                if (!s.catalogId.isEmpty()) installedByCatalog.put(s.catalogId, s);
            }
            notifyDataSetChanged();
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(McpItemMarketplaceBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            McpCatalogEntry e = items.get(pos);
            Context ctx = h.b.getRoot().getContext();
            h.b.itemMarketName.setText(e.name);
            h.b.itemMarketKindBadge.setText(e.entryKindLabel());
            h.b.itemMarketDesc.setText(e.description);
            h.b.itemMarketMeta.setText(e.category + " · " + e.licence);

            McpServerEntity inst = installedByCatalog.get(e.id);
            if (!e.isMcpServer && !McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(e.entryKind)) {
                h.b.itemMarketStatus.setText("Reference");
                h.b.itemMarketStatus.setTextColor(ContextCompat.getColor(ctx, R.color.mcp_muted));
            } else if (inst != null) {
                boolean connected = "connected".equals(inst.lastStatus);
                boolean pendingRt = "runtime_unavailable".equals(inst.lastStatus) || "pending_runtime".equals(inst.installState);
                h.b.itemMarketStatus.setText(connected ? "Connected" : pendingRt ? "Runtime needed" : "Installed");
                int col = connected ? R.color.mcp_success : pendingRt ? R.color.mcp_warn : R.color.mcp_primary;
                h.b.itemMarketStatus.setTextColor(ContextCompat.getColor(ctx, col));
            } else {
                h.b.itemMarketStatus.setText(e.requiresRuntime ? "Requires runtime" : "Available");
                h.b.itemMarketStatus.setTextColor(ContextCompat.getColor(ctx,
                        e.requiresRuntime ? R.color.mcp_warn : R.color.mcp_primary));
            }
            h.b.getRoot().setOnClickListener(v -> listener.onClick(e));
        }

        @Override public int getItemCount() { return items.size(); }

        static final class VH extends RecyclerView.ViewHolder {
            final McpItemMarketplaceBinding b;
            VH(McpItemMarketplaceBinding b) { super(b.getRoot()); this.b = b; }
        }
    }

    static final class InstalledAdapter extends RecyclerView.Adapter<InstalledAdapter.VH> {
        interface Listener {
            void onToggle(McpServerEntity s, boolean enabled);
            void onConnect(McpServerEntity s);
            void onAuth(McpServerEntity s);
            void onPermissions(McpServerEntity s);
            void onRemove(McpServerEntity s);
        }
        private final List<McpServerEntity> items = new ArrayList<McpServerEntity>();
        private final Listener listener;

        InstalledAdapter(Listener listener) { this.listener = listener; }

        void submit(List<McpServerEntity> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(McpItemServerBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            McpServerEntity s = items.get(pos);
            Context ctx = h.b.getRoot().getContext();
            boolean isBuiltin = BuiltinUiUxTools.SERVER_ID.equals(s.id);
            h.b.itemSrvName.setText(s.displayName + " (" + s.transportType.toUpperCase(Locale.ROOT) + ")");
            h.b.itemSrvEndpoint.setText(isBuiltin ? "Offline native Java tools"
                    : (!s.endpoint.isEmpty() ? McpRedactor.maskUrlForDisplay(s.endpoint) : s.command));

            int statusColor = R.color.mcp_muted;
            String statusText;
            if ("connected".equals(s.lastStatus)) {
                statusColor = R.color.mcp_success;
                statusText = isBuiltin ? "Ready offline" : "Connected · " + s.lastLatencyMs + " ms";
            } else if ("connecting".equals(s.lastStatus)) {
                statusColor = R.color.mcp_primary;
                statusText = "Connecting…";
            } else if ("auth_failed".equals(s.lastStatus)) {
                statusColor = R.color.mcp_error;
                statusText = "Authentication failed: " + s.lastError;
            } else if ("timeout".equals(s.lastStatus)) {
                statusColor = R.color.mcp_warn;
                statusText = "Timed out: " + s.lastError;
            } else if ("runtime_unavailable".equals(s.lastStatus)) {
                statusColor = R.color.mcp_warn;
                statusText = "Runtime unavailable on Android";
            } else if ("error".equals(s.lastStatus)) {
                statusColor = R.color.mcp_error;
                statusText = "Error: " + s.lastError;
            } else {
                statusText = "Disconnected · tap Test & Connect";
            }
            h.b.itemSrvStatus.setText(statusText);
            h.b.itemSrvStatus.setTextColor(ContextCompat.getColor(ctx, statusColor));

            h.b.itemSrvSwitch.setOnCheckedChangeListener(null);
            h.b.itemSrvSwitch.setChecked(s.enabled);
            h.b.itemSrvSwitch.setOnCheckedChangeListener((btn, checked) -> listener.onToggle(s, checked));

            h.b.btnSrvConnect.setEnabled(!isBuiltin);
            h.b.btnSrvAuth.setEnabled(!isBuiltin);
            h.b.btnSrvRemove.setText(isBuiltin ? "Disable All" : "Remove");
            h.b.btnSrvConnect.setOnClickListener(v -> listener.onConnect(s));
            h.b.btnSrvAuth.setOnClickListener(v -> listener.onAuth(s));
            h.b.btnSrvPerms.setOnClickListener(v -> listener.onPermissions(s));
            h.b.btnSrvRemove.setOnClickListener(v -> listener.onRemove(s));
        }

        @Override public int getItemCount() { return items.size(); }

        static final class VH extends RecyclerView.ViewHolder {
            final McpItemServerBinding b;
            VH(McpItemServerBinding b) { super(b.getRoot()); this.b = b; }
        }
    }

    static final class ToolsAdapter extends RecyclerView.Adapter<ToolsAdapter.VH> {
        interface Listener {
            void onToggle(McpToolPermissionEntity tool, boolean enabled);
            void onRun(McpToolPermissionEntity tool);
        }
        private final List<McpToolPermissionEntity> items = new ArrayList<McpToolPermissionEntity>();
        private final Map<String, String> serverNames = new HashMap<String, String>();
        private final Listener listener;

        ToolsAdapter(Listener listener) { this.listener = listener; }

        void submit(List<McpToolPermissionEntity> list, Map<String, String> names) {
            items.clear();
            items.addAll(list);
            serverNames.clear();
            serverNames.putAll(names);
            notifyDataSetChanged();
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(McpItemToolBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            McpToolPermissionEntity t = items.get(pos);
            h.b.itemToolName.setText(t.toolName);
            String sName = serverNames.get(t.serverId);
            boolean builtin = BuiltinUiUxTools.SERVER_ID.equals(t.serverId);
            h.b.itemToolSource.setText(builtin ? "Built-in UI/UX · Offline" : (sName == null ? t.serverId : sName));
            h.b.itemToolDesc.setText(t.description.isEmpty() ? "No description provided by server." : t.description);
            h.b.itemToolRisk.setText(t.requireConfirmation ? "Requires user confirmation"
                    : t.destructiveHint ? "Potential side effects" : (t.enabled ? "Approved for AI" : "Disabled for AI"));
            h.b.itemToolSwitch.setOnCheckedChangeListener(null);
            h.b.itemToolSwitch.setChecked(t.enabled);
            h.b.itemToolSwitch.setOnCheckedChangeListener((btn, checked) -> listener.onToggle(t, checked));
            h.b.btnToolRun.setOnClickListener(v -> listener.onRun(t));
        }

        @Override public int getItemCount() { return items.size(); }

        static final class VH extends RecyclerView.ViewHolder {
            final McpItemToolBinding b;
            VH(McpItemToolBinding b) { super(b.getRoot()); this.b = b; }
        }
    }

    static final class DiagnosticsAdapter extends RecyclerView.Adapter<DiagnosticsAdapter.VH> {
        private final List<McpDiagnosticEntity> items = new ArrayList<McpDiagnosticEntity>();
        private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);

        void submit(List<McpDiagnosticEntity> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(McpItemDiagnosticBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            McpDiagnosticEntity d = items.get(pos);
            Context ctx = h.b.getRoot().getContext();
            h.b.itemDiagHeader.setText((d.success ? "OK · " : "FAIL · ") + d.serverName + " · " + d.eventType);
            h.b.itemDiagHeader.setTextColor(ContextCompat.getColor(ctx, d.success ? R.color.mcp_success : R.color.mcp_error));
            String ts = fmt.format(new Date(d.timestampMs));
            h.b.itemDiagMeta.setText(ts + (d.latencyMs > 0 ? " · " + d.latencyMs + "ms" : ""));
            h.b.itemDiagMsg.setText(d.message);
        }

        @Override public int getItemCount() { return items.size(); }

        static final class VH extends RecyclerView.ViewHolder {
            final McpItemDiagnosticBinding b;
            VH(McpItemDiagnosticBinding b) { super(b.getRoot()); this.b = b; }
        }
    }
}
