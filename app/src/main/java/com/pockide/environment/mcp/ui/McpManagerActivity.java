package com.pockide.environment.mcp.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.transition.TransitionManager;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.navigationrail.NavigationRailView;
import com.pockide.environment.R;
import com.pockide.environment.databinding.McpScreenAddCustomBinding;
import com.pockide.environment.databinding.McpScreenAuditBinding;
import com.pockide.environment.databinding.McpScreenAuthBinding;
import com.pockide.environment.databinding.McpScreenBrowserBinding;
import com.pockide.environment.databinding.McpScreenDetailsBinding;
import com.pockide.environment.databinding.McpScreenDiagnosticsBinding;
import com.pockide.environment.databinding.McpScreenInstalledBinding;
import com.pockide.environment.databinding.McpScreenMarketplaceBinding;
import com.pockide.environment.databinding.McpScreenOverviewBinding;
import com.pockide.environment.databinding.McpScreenPermissionsBinding;
import com.pockide.environment.databinding.McpScreenRuntimesBinding;
import com.pockide.environment.databinding.McpScreenToolsBinding;
import com.pockide.environment.mcp.McpConfigIo;
import com.pockide.environment.mcp.McpHealthCheckWorker;
import com.pockide.environment.mcp.McpRepository;
import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.builtin.McpUiUxAuditEngine;
import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.catalog.McpMarketplaceCatalog;
import com.pockide.environment.mcp.db.McpDiagnosticEntity;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.db.McpToolPermissionEntity;
import com.pockide.environment.mcp.runtime.McpRuntimeManager;
import com.pockide.environment.mcp.security.McpCredentialVault;
import com.pockide.environment.mcp.security.McpOAuthPkceManager;
import com.pockide.environment.mcp.security.McpRedactor;
import com.pockide.environment.mcp.security.McpSecurityPolicy;
import com.pockide.environment.mcp.transport.McpCancellationToken;
import com.pockide.environment.mcp.transport.McpProtocol;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dedicated Material Design 3 Java/XML Activity hosting all 10 Pocket IDE MCP Manager screens:
 * 1. Overview  2. Marketplace  3. Server Details  4. Add Custom  5. Authentication
 * 6. Installed 7. Available Tools  8. Permissions  9. Diagnostics  10. Runtime Manager
 */
public class McpManagerActivity extends AppCompatActivity {
    public static final String EXTRA_START_SCREEN = "extra_start_screen";
    public static final String EXTRA_LIGHT_THEME = "extra_light_theme";
    public static final String EXTRA_PROJECT_DIR = "extra_project_dir";
    public static final String EXTRA_AUDIT_FILE_NAME = "extra_audit_file_name";
    public static final String EXTRA_AUDIT_FILE_CONTENT = "extra_audit_file_content";
    public static final String SCREEN_OVERVIEW = "overview";
    public static final String SCREEN_MARKETPLACE = "marketplace";
    public static final String SCREEN_DETAILS = "details";
    public static final String SCREEN_ADD_CUSTOM = "add_custom";
    public static final String SCREEN_AUTH = "auth";
    public static final String SCREEN_INSTALLED = "installed";
    public static final String SCREEN_TOOLS = "tools";
    public static final String SCREEN_PERMISSIONS = "permissions";
    public static final String SCREEN_DIAGNOSTICS = "diagnostics";
    public static final String SCREEN_RUNTIMES = "runtimes";
    public static final String SCREEN_BROWSER = "browser";
    public static final String SCREEN_AUDIT = "audit";

    private McpRepository repo;
    private View container;
    private com.google.android.material.appbar.MaterialToolbar toolbar;
    private BottomNavigationView bottomNav;
    private NavigationRailView navRail;

    private final Deque<NavState> backStack = new ArrayDeque<NavState>();
    private NavState current = new NavState(SCREEN_OVERVIEW, "");
    private String marketCategory = McpMarketplaceCatalog.CAT_ALL;
    private String marketQuery = "";
    private String toolsQuery = "";
    private int toolsFilterMode = 0; // 0 all, 1 builtin, 2 remote
    private int browserMode = 0; // 0 resources, 1 prompts
    private String browserServerId = BuiltinUiUxTools.SERVER_ID;
    private String projectDirPath = "";
    private String auditFileName = "";
    private String auditFileContent = "";

    private static final class NavState {
        final String screen;
        final String targetId;
        NavState(String screen, String targetId) { this.screen = screen; this.targetId = targetId == null ? "" : targetId; }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean isLight;
        if (getIntent().hasExtra(EXTRA_LIGHT_THEME)) {
            isLight = getIntent().getBooleanExtra(EXTRA_LIGHT_THEME, false);
        } else {
            int themeIdx = getSharedPreferences("pockide_prefs", MODE_PRIVATE).getInt("theme", 12);
            isLight = (themeIdx == 4 || themeIdx == 7 || themeIdx == 9);
        }
        AppCompatDelegate.setDefaultNightMode(isLight ? AppCompatDelegate.MODE_NIGHT_NO : AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mcp_manager);

        repo = McpRepository.get(this);
        toolbar = findViewById(R.id.mcp_toolbar);
        container = findViewById(R.id.mcp_content_container);
        bottomNav = findViewById(R.id.mcp_bottom_nav);
        navRail = findViewById(R.id.mcp_nav_rail);

        toolbar.setNavigationOnClickListener(v -> handleBack());
        findViewById(R.id.mcp_fab_add).setOnClickListener(v -> navigate(SCREEN_ADD_CUSTOM, "", true));

        if (bottomNav != null) {
            bottomNav.setOnItemSelectedListener(item -> onNavItem(item.getItemId()));
        }
        if (navRail != null) {
            navRail.setOnItemSelectedListener(item -> onNavItem(item.getItemId()));
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() { handleBack(); }
        });

        readLaunchExtras(getIntent());
        String start = getIntent().getStringExtra(EXTRA_START_SCREEN);
        repo.ensureInitialized(() -> {
            if (!handleOAuthCallbackIntent(getIntent())) {
                navigate(start == null || start.isEmpty() ? SCREEN_OVERVIEW : start, "", false);
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readLaunchExtras(intent);
        if (!handleOAuthCallbackIntent(intent)) {
            String start = intent != null ? intent.getStringExtra(EXTRA_START_SCREEN) : null;
            if (start != null && !start.isEmpty()) navigate(start, "", false);
        }
    }

    private void readLaunchExtras(Intent intent) {
        if (intent == null) return;
        String pd = intent.getStringExtra(EXTRA_PROJECT_DIR);
        if (pd != null) projectDirPath = pd;
        String fn = intent.getStringExtra(EXTRA_AUDIT_FILE_NAME);
        if (fn != null) auditFileName = fn;
        String fc = intent.getStringExtra(EXTRA_AUDIT_FILE_CONTENT);
        if (fc != null) auditFileContent = fc;
    }

    private boolean handleOAuthCallbackIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return false;
        Uri data = intent.getData();
        if (!McpOAuthPkceManager.REDIRECT_SCHEME.equalsIgnoreCase(data.getScheme())
                || !McpOAuthPkceManager.REDIRECT_HOST.equalsIgnoreCase(data.getHost())) {
            return false;
        }
        processOAuthCallbackUri(data);
        return true;
    }

    private void processOAuthCallbackUri(Uri uri) {
        McpOAuthPkceManager.PendingSession pending = McpOAuthPkceManager.getActivePending();
        try {
            String code = McpOAuthPkceManager.validateCallbackAndExtractCode(uri, pending);
            Toast.makeText(this, "Exchanging OAuth code securely…", Toast.LENGTH_SHORT).show();
            repo.executor().execute(() -> {
                try {
                    McpOAuthPkceManager.TokenResult tr = McpOAuthPkceManager.exchangeCodeForTokens(pending, code);
                    McpCredentialVault.StoredSecret sec = new McpCredentialVault.StoredSecret();
                    sec.token = tr.accessToken;
                    sec.oauthRefreshToken = tr.refreshToken;
                    sec.expiresAtMs = tr.expiresAtMs;
                    repo.saveCredentials(pending.serverId, "oauth", "", sec, err -> {
                        if (err.isEmpty()) {
                            Toast.makeText(this, "OAuth sign-in saved encrypted in Android Keystore.", Toast.LENGTH_LONG).show();
                            navigate(SCREEN_AUTH, pending.serverId, false);
                        } else {
                            Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Exception ex) {
                    repo.postMain(() -> Toast.makeText(this, "OAuth failed: " + McpRedactor.redact(ex.getMessage()), Toast.LENGTH_LONG).show());
                }
            });
        } catch (Exception e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private boolean onNavItem(int id) {
        backStack.clear();
        if (id == R.id.nav_mcp_overview) navigate(SCREEN_OVERVIEW, "", false);
        else if (id == R.id.nav_mcp_marketplace) navigate(SCREEN_MARKETPLACE, "", false);
        else if (id == R.id.nav_mcp_installed) navigate(SCREEN_INSTALLED, "", false);
        else if (id == R.id.nav_mcp_tools) navigate(SCREEN_TOOLS, "", false);
        else if (id == R.id.nav_mcp_runtimes) navigate(SCREEN_RUNTIMES, "", false);
        return true;
    }

    private void handleBack() {
        if (!backStack.isEmpty()) {
            NavState prev = backStack.pop();
            current = prev;
            renderCurrent();
        } else {
            finish();
        }
    }

    private void navigate(String screen, String targetId, boolean pushBack) {
        if (pushBack && current != null) backStack.push(current);
        current = new NavState(screen, targetId);
        renderCurrent();
    }

    private void renderCurrent() {
        android.view.ViewGroup group = (android.view.ViewGroup) container;
        TransitionManager.beginDelayedTransition(group);
        group.removeAllViews();

        switch (current.screen) {
            case SCREEN_MARKETPLACE: renderMarketplace(group); break;
            case SCREEN_DETAILS: renderDetails(group, current.targetId); break;
            case SCREEN_ADD_CUSTOM: renderAddCustom(group); break;
            case SCREEN_AUTH: renderAuth(group, current.targetId); break;
            case SCREEN_INSTALLED: renderInstalled(group); break;
            case SCREEN_TOOLS: renderTools(group); break;
            case SCREEN_PERMISSIONS: renderPermissions(group, current.targetId); break;
            case SCREEN_DIAGNOSTICS: renderDiagnostics(group); break;
            case SCREEN_RUNTIMES: renderRuntimes(group); break;
            case SCREEN_BROWSER: renderBrowser(group, current.targetId); break;
            case SCREEN_AUDIT: renderAudit(group); break;
            default: renderOverview(group); break;
        }
    }

    // ------------------------------------------------------------------ 1. Overview
    private void renderOverview(android.view.ViewGroup parent) {
        toolbar.setTitle("MCP Manager");
        toolbar.setSubtitle("Overview");
        McpScreenOverviewBinding b = McpScreenOverviewBinding.inflate(getLayoutInflater(), parent, true);
        b.btnOverviewMarketplace.setOnClickListener(v -> navigate(SCREEN_MARKETPLACE, "", true));
        b.btnOverviewAddCustom.setOnClickListener(v -> navigate(SCREEN_ADD_CUSTOM, "", true));
        b.cardOpenAudit.setOnClickListener(v -> navigate(SCREEN_AUDIT, "", true));
        b.cardOpenBrowser.setOnClickListener(v -> navigate(SCREEN_BROWSER, browserServerId, true));
        b.cardOpenDiagnostics.setOnClickListener(v -> navigate(SCREEN_DIAGNOSTICS, "", true));
        b.cardOpenPermissions.setOnClickListener(v -> navigate(SCREEN_PERMISSIONS, "", true));
        b.cardOpenRuntimes.setOnClickListener(v -> navigate(SCREEN_RUNTIMES, "", true));

        repo.loadOverview(snap -> {
            b.statConnectedValue.setText(String.valueOf(snap.connectedServers));
            b.statApprovedToolsValue.setText(String.valueOf(snap.approvedRemoteTools + snap.builtinToolsApproved));
            b.statBuiltinValue.setText(String.valueOf(snap.builtinToolsTotal));
            b.statErrorsValue.setText(String.valueOf(snap.recentErrors));
            b.overviewSubtitle.setText(snap.totalServers + " external server(s) configured · "
                    + snap.discoveredRemoteTools + " remote tool(s) discovered · "
                    + snap.builtinToolsTotal + " offline built-in UI/UX tools ready.");
        });
    }

    // ------------------------------------------------------------------ 2. Marketplace
    private void renderMarketplace(android.view.ViewGroup parent) {
        toolbar.setTitle("MCP Marketplace");
        toolbar.setSubtitle("Verified integrations & references");
        McpScreenMarketplaceBinding b = McpScreenMarketplaceBinding.inflate(getLayoutInflater(), parent, true);

        McpAdapters.MarketplaceAdapter adapter = new McpAdapters.MarketplaceAdapter(
                entry -> navigate(SCREEN_DETAILS, entry.id, true));
        b.marketRecycler.setLayoutManager(new LinearLayoutManager(this));
        b.marketRecycler.setAdapter(adapter);

        Runnable reload = () -> repo.listServers(installed -> {
            List<McpCatalogEntry> filtered = McpMarketplaceCatalog.filter(marketCategory, marketQuery);
            adapter.submit(filtered, installed);
            b.marketEmpty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        });

        for (String cat : McpMarketplaceCatalog.CATEGORIES) {
            Chip chip = new Chip(this);
            chip.setText(cat);
            chip.setCheckable(true);
            chip.setChecked(cat.equals(marketCategory));
            chip.setMinHeight(dp(48));
            chip.setOnClickListener(v -> {
                marketCategory = cat;
                reload.run();
            });
            b.marketCategoryChips.addView(chip);
        }

        b.marketSearchInput.setText(marketQuery);
        b.marketSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                marketQuery = s == null ? "" : s.toString();
                reload.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        reload.run();
    }

    // ------------------------------------------------------------------ 3. Server Details
    private void renderDetails(android.view.ViewGroup parent, String catalogId) {
        McpCatalogEntry e = McpMarketplaceCatalog.findById(catalogId);
        if (e == null) { handleBack(); return; }
        toolbar.setTitle(e.name);
        toolbar.setSubtitle(e.entryKindLabel());
        McpScreenDetailsBinding b = McpScreenDetailsBinding.inflate(getLayoutInflater(), parent, true);
        b.detailKindBadge.setText(e.entryKindLabel());
        b.detailName.setText(e.name);
        b.detailDesc.setText(e.description);

        StringBuilder meta = new StringBuilder();
        meta.append("Category: ").append(e.category).append("\n");
        meta.append("Licence: ").append(e.licence).append("\n");
        meta.append("Transport: ").append(e.transportType).append("\n");
        meta.append("Install method: ").append(e.installMethod).append("\n");
        if (!e.remoteEndpoint.isEmpty()) meta.append("Remote endpoint: ").append(e.remoteEndpoint).append("\n");
        if (!e.localEndpoint.isEmpty()) meta.append("Local endpoint: ").append(e.localEndpoint).append("\n");
        meta.append("Authentication: ").append(e.authRequirement).append("\n");
        meta.append("Supported platforms: ").append(e.supportedPlatforms).append("\n\n");
        meta.append("Dependencies:\n");
        for (String dep : e.dependencies) meta.append("• ").append(dep).append("\n");
        meta.append("\nCapabilities:\n");
        for (String cap : e.capabilities) meta.append("• ").append(cap).append("\n");
        meta.append("\nConnection Instructions:\n").append(e.connectionInstructions).append("\n\n");
        meta.append("Known Limitations:\n").append(e.limitations);
        b.detailMetadataBody.setText(meta.toString());

        if (e.repositoryUrl.isEmpty()) {
            b.btnDetailRepo.setVisibility(View.GONE);
        } else {
            b.btnDetailRepo.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(e.repositoryUrl))));
        }

        if (!e.isMcpServer && !McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(e.entryKind)) {
            b.detailStatusBanner.setText("This item is classified as " + e.entryKindLabel()
                    + ". It is not an MCP server and cannot be connected as a JSON-RPC endpoint.");
            b.btnDetailPrimary.setText("Open Runtime Info");
            b.btnDetailPrimary.setOnClickListener(v -> navigate(SCREEN_RUNTIMES, "", true));
            return;
        }

        repo.listServers(list -> {
            McpServerEntity installed = null;
            for (McpServerEntity s : list) {
                if (e.id.equals(s.catalogId)) { installed = s; break; }
            }
            if (installed != null) {
                final McpServerEntity srv = installed;
                b.detailSecondaryActions.setVisibility(View.VISIBLE);
                b.btnDetailBrowse.setVisibility(View.VISIBLE);
                b.btnDetailBrowse.setOnClickListener(v -> navigate(SCREEN_BROWSER, srv.id, true));
                b.detailStatusBanner.setText("Status: " + srv.lastStatus
                        + (srv.lastError.isEmpty() ? "" : "\n" + srv.lastError));
                if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(e.entryKind)) {
                    b.btnDetailPrimary.setText("Open Built-in Tools");
                    b.btnDetailPrimary.setOnClickListener(v -> { toolsFilterMode = 1; navigate(SCREEN_TOOLS, "", true); });
                    b.btnDetailAuth.setEnabled(false);
                } else {
                    b.btnDetailPrimary.setText("Test & Connect");
                    b.btnDetailPrimary.setOnClickListener(v -> runConnectWithToast(srv));
                    b.btnDetailAuth.setOnClickListener(v -> navigate(SCREEN_AUTH, srv.id, true));
                }
                b.btnDetailPermissions.setOnClickListener(v -> navigate(SCREEN_PERMISSIONS, srv.id, true));
            } else {
                b.detailStatusBanner.setText(e.requiresRuntime
                        ? "Runtime required: Android does not bundle Node.js/npm/browser binaries."
                        : "Ready to add. Review permissions, licence, and source before installing.");
                b.btnDetailPrimary.setText(e.requiresRuntime ? "Save STDIO Config" : "Add to Pocket IDE");
                b.btnDetailPrimary.setOnClickListener(v -> McpDialogs.showInstallConsentDialog(this, e, () -> {
                    repo.executor().execute(() -> {
                        McpServerEntity added = repo.installFromCatalogSync(e, e.preferredEndpoint());
                        repo.postMain(() -> {
                            Toast.makeText(this, "Added " + added.displayName, Toast.LENGTH_SHORT).show();
                            renderCurrent();
                        });
                    });
                }));
            }
        });
    }

    // ------------------------------------------------------------------ 4. Add Custom Server
    private void renderAddCustom(android.view.ViewGroup parent) {
        toolbar.setTitle("Add Custom Server");
        toolbar.setSubtitle("HTTP, SSE, WebSocket, STDIO or JSON");
        McpScreenAddCustomBinding b = McpScreenAddCustomBinding.inflate(getLayoutInflater(), parent, true);

        b.btnCustomPasteJson.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (cs != null) b.customEndpointInput.setText(cs.toString());
            }
        });

        b.customEndpointInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String t = s == null ? "" : s.toString().trim();
                if (t.startsWith("http://") || t.startsWith("https://") || t.startsWith("ws://") || t.startsWith("wss://")) {
                    McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(t);
                    b.customSecurityPreview.setText(check.message);
                    int col = check.isSecure ? R.color.mcp_success : check.requiresHttpApproval ? R.color.mcp_warn : R.color.mcp_muted;
                    b.customSecurityPreview.setTextColor(ContextCompat.getColor(McpManagerActivity.this, col));
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        b.btnCustomSaveConnect.setOnClickListener(v -> {
            String name = String.valueOf(b.customNameInput.getText()).trim();
            String raw = String.valueOf(b.customEndpointInput.getText()).trim();
            boolean allowInsecure = b.customAllowHttpSwitch.isChecked();
            String tr = b.chipTrSse.isChecked() ? McpProtocol.TRANSPORT_SSE
                    : b.chipTrWs.isChecked() ? McpProtocol.TRANSPORT_WEBSOCKET
                    : b.chipTrStdio.isChecked() ? McpProtocol.TRANSPORT_STDIO
                    : McpProtocol.TRANSPORT_HTTP;

            if (raw.isEmpty()) {
                Toast.makeText(this, "Enter an endpoint URL, JSON config, or STDIO command.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (raw.startsWith("{") || raw.startsWith("[")) {
                importCustomJson(raw, name, allowInsecure);
                return;
            }

            McpServerEntity entity = new McpServerEntity();
            entity.displayName = name.isEmpty() ? "Custom MCP" : name;
            entity.category = McpMarketplaceCatalog.CAT_CUSTOM;
            entity.transportType = tr;
            entity.insecureHttpApproved = allowInsecure;
            if (McpProtocol.TRANSPORT_STDIO.equals(tr)) {
                String[] parts = raw.split("\\s+");
                entity.command = parts[0];
                JSONArray args = new JSONArray();
                for (int i = 1; i < parts.length; i++) args.put(parts[i]);
                entity.argsJson = args.toString();
                entity.entryKind = McpCatalogEntry.KIND_STDIO_MCP;
                entity.installState = "pending_runtime";
                entity.lastStatus = "runtime_unavailable";
            } else {
                McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(raw);
                if (!check.valid) {
                    Toast.makeText(this, check.message, Toast.LENGTH_LONG).show();
                    return;
                }
                if (check.requiresHttpApproval && !allowInsecure) {
                    Toast.makeText(this, "Enable 'Allow insecure plaintext HTTP/WS' or switch to HTTPS/WSS.", Toast.LENGTH_LONG).show();
                    return;
                }
                entity.endpoint = raw;
                entity.entryKind = McpProtocol.TRANSPORT_WEBSOCKET.equals(tr) ? McpCatalogEntry.KIND_WEBSOCKET_MCP
                        : (check.isLoopback ? McpCatalogEntry.KIND_LOCAL_HTTP_MCP : McpCatalogEntry.KIND_REMOTE_HTTP_MCP);
                entity.installState = "installed";
                entity.lastStatus = "disconnected";
            }
            entity.enabled = false;
            repo.upsertServer(entity, saved -> {
                Toast.makeText(this, "Saved " + saved.displayName + " · testing handshake…", Toast.LENGTH_SHORT).show();
                runConnectWithToast(saved);
                navigate(SCREEN_INSTALLED, "", false);
            });
        });
    }

    private void importCustomJson(String raw, String fallbackName, boolean allowInsecure) {
        McpConfigIo.ImportResult res = McpConfigIo.parseImportJson(raw, allowInsecure);
        if (!res.error.isEmpty()) {
            Toast.makeText(this, res.error, Toast.LENGTH_LONG).show();
            return;
        }
        int count = res.servers.size();
        for (McpConfigIo.ImportedServer is : res.servers) {
            repo.upsertServer(is.entity, saved -> {
                if (is.secret != null && !is.secret.isEmpty()) {
                    repo.saveCredentials(saved.id, is.authType, is.authHeaderName, is.secret, err -> {});
                }
            });
        }
        String extra = res.warnings.isEmpty() ? "" : "\n" + res.warnings.get(0);
        Toast.makeText(this, "Imported " + count + " server(s) with Keystore-encrypted credentials." + extra, Toast.LENGTH_LONG).show();
        navigate(SCREEN_INSTALLED, "", false);
    }

    // ------------------------------------------------------------------ 5. Authentication
    private void renderAuth(android.view.ViewGroup parent, String serverId) {
        toolbar.setTitle("Authentication");
        toolbar.setSubtitle("Android Keystore AES-256-GCM");
        McpScreenAuthBinding b = McpScreenAuthBinding.inflate(getLayoutInflater(), parent, true);
        repo.getServer(serverId, s -> {
            if (s == null) { handleBack(); return; }
            b.authServerTitle.setText(s.displayName);
            boolean hasSaved = !s.authRefId.isEmpty() && repo.vault().hasSecret(s.authRefId);
            b.authCurrentState.setText("Current mode: " + s.authType
                    + "\nStored secret: " + (hasSaved ? "Encrypted in Android Keystore" : "None"));
            b.authHeaderInput.setText(s.authHeaderName);
            if ("none".equals(s.authType)) b.chipAuthNone.setChecked(true);
            else if ("api_key".equals(s.authType)) b.chipAuthApikey.setChecked(true);
            else if ("query_token".equals(s.authType)) b.chipAuthQuery.setChecked(true);
            else if ("oauth".equals(s.authType)) b.chipAuthOauth.setChecked(true);
            else b.chipAuthBearer.setChecked(true);

            b.oauthAuthUrlInput.setText(s.oauthAuthEndpoint);
            b.oauthTokenUrlInput.setText(s.oauthTokenEndpoint);
            b.oauthClientIdInput.setText(s.oauthClientId);
            b.authOauthPanel.setVisibility("oauth".equals(s.authType) ? View.VISIBLE : View.GONE);

            b.authTypeChips.setOnCheckedStateChangeListener((g, ids) -> {
                b.authOauthPanel.setVisibility(b.chipAuthOauth.isChecked() ? View.VISIBLE : View.GONE);
                if (b.chipAuthQuery.isChecked()) {
                    b.authWarningText.setText("Note: Query tokens (e.g. Penpot ?userToken=) may appear in proxy logs. Prefer Bearer header when supported.");
                    b.authWarningText.setTextColor(ContextCompat.getColor(this, R.color.mcp_warn));
                } else {
                    b.authWarningText.setText(R.string.mcp_no_secrets_hint);
                    b.authWarningText.setTextColor(ContextCompat.getColor(this, R.color.mcp_muted));
                }
            });

            b.btnOauthDiscover.setOnClickListener(v -> {
                Toast.makeText(this, "Discovering OAuth metadata…", Toast.LENGTH_SHORT).show();
                repo.executor().execute(() -> {
                    try {
                        McpOAuthPkceManager.DiscoveryMetadata m = McpOAuthPkceManager.discoverMetadata(s.endpoint);
                        repo.saveOAuthMetadata(s.id, m.authorizationEndpoint, m.tokenEndpoint,
                                String.valueOf(b.oauthClientIdInput.getText()).trim(), () -> {
                                    b.oauthAuthUrlInput.setText(m.authorizationEndpoint);
                                    b.oauthTokenUrlInput.setText(m.tokenEndpoint);
                                    Toast.makeText(this, "Discovered endpoints from " + m.source, Toast.LENGTH_LONG).show();
                                });
                    } catch (Exception ex) {
                        repo.postMain(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            });

            b.btnOauthStart.setOnClickListener(v -> {
                String authUrl = String.valueOf(b.oauthAuthUrlInput.getText()).trim();
                String tokUrl = String.valueOf(b.oauthTokenUrlInput.getText()).trim();
                String cid = String.valueOf(b.oauthClientIdInput.getText()).trim();
                repo.saveOAuthMetadata(s.id, authUrl, tokUrl, cid, () -> {
                    try {
                        Uri launch = McpOAuthPkceManager.startSession(s.id, authUrl, tokUrl, cid, "");
                        startActivity(new Intent(Intent.ACTION_VIEW, launch));
                        Toast.makeText(this, "Complete sign-in in browser, then return to Pocket IDE.", Toast.LENGTH_LONG).show();
                    } catch (Exception ex) {
                        Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            });

            b.btnOauthRefresh.setOnClickListener(v -> {
                McpCredentialVault.StoredSecret cur = hasSaved ? repo.vault().loadSecret(s.authRefId) : null;
                if (cur == null || cur.oauthRefreshToken.isEmpty()) {
                    Toast.makeText(this, "No refresh token stored yet.", Toast.LENGTH_SHORT).show();
                    return;
                }
                String tokUrl = String.valueOf(b.oauthTokenUrlInput.getText()).trim();
                String cid = String.valueOf(b.oauthClientIdInput.getText()).trim();
                repo.executor().execute(() -> {
                    try {
                        McpOAuthPkceManager.TokenResult tr = McpOAuthPkceManager.refreshAccessToken(tokUrl, cid, cur.oauthRefreshToken);
                        cur.token = tr.accessToken;
                        if (!tr.refreshToken.isEmpty()) cur.oauthRefreshToken = tr.refreshToken;
                        cur.expiresAtMs = tr.expiresAtMs;
                        repo.saveCredentials(s.id, "oauth", "", cur, err -> {
                            Toast.makeText(this, err.isEmpty() ? "OAuth token refreshed." : err, Toast.LENGTH_LONG).show();
                            renderCurrent();
                        });
                    } catch (Exception ex) {
                        repo.postMain(() -> Toast.makeText(this, "Refresh failed: " + McpRedactor.redact(ex.getMessage()), Toast.LENGTH_LONG).show());
                    }
                });
            });

            b.btnOauthPasteCallback.setOnClickListener(v -> {
                android.widget.EditText in = new android.widget.EditText(this);
                in.setHint("pocketide://mcp-oauth/callback?code=...&state=...");
                in.setMinHeight(dp(48));
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Paste OAuth Callback URI")
                        .setView(in)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Complete", (d, w) -> processOAuthCallbackUri(Uri.parse(String.valueOf(in.getText()).trim())))
                        .show();
            });

            b.btnAuthSave.setOnClickListener(v -> {
                String mode = b.chipAuthNone.isChecked() ? "none"
                        : b.chipAuthApikey.isChecked() ? "api_key"
                        : b.chipAuthQuery.isChecked() ? "query_token"
                        : b.chipAuthOauth.isChecked() ? "oauth" : "bearer";
                String hdr = String.valueOf(b.authHeaderInput.getText()).trim();
                String tok = String.valueOf(b.authTokenInput.getText()).trim();
                McpCredentialVault.StoredSecret sec = hasSaved ? repo.vault().loadSecret(s.authRefId) : new McpCredentialVault.StoredSecret();
                if (!tok.isEmpty()) sec.token = tok;
                if (!hdr.isEmpty()) sec.headerName = hdr;
                repo.saveCredentials(s.id, mode, hdr, "none".equals(mode) ? null : sec, err -> {
                    if (err.isEmpty()) {
                        b.authTokenInput.setText("");
                        Toast.makeText(this, "Saved securely in Android Keystore.", Toast.LENGTH_SHORT).show();
                        renderCurrent();
                    } else {
                        Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                    }
                });
            });

            b.btnAuthRevoke.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                    .setTitle("Disconnect & Revoke?")
                    .setMessage("This clears the active session, disables the server, and deletes its encrypted credentials.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Revoke", (d, w) -> repo.disconnectAndRevoke(s.id, true, () -> {
                        Toast.makeText(this, "Disconnected and revoked credentials.", Toast.LENGTH_SHORT).show();
                        renderCurrent();
                    }))
                    .show());
        });
    }

    // ------------------------------------------------------------------ 6. Installed Servers
    private void renderInstalled(android.view.ViewGroup parent) {
        toolbar.setTitle("Installed Servers");
        toolbar.setSubtitle("Room-persisted MCP endpoints");
        McpScreenInstalledBinding b = McpScreenInstalledBinding.inflate(getLayoutInflater(), parent, true);
        McpAdapters.InstalledAdapter adapter = new McpAdapters.InstalledAdapter(new McpAdapters.InstalledAdapter.Listener() {
            @Override public void onToggle(McpServerEntity s, boolean enabled) {
                repo.setServerEnabled(s.id, enabled, () -> renderCurrent());
            }
            @Override public void onConnect(McpServerEntity s) { runConnectWithToast(s); }
            @Override public void onAuth(McpServerEntity s) { navigate(SCREEN_AUTH, s.id, true); }
            @Override public void onPermissions(McpServerEntity s) { navigate(SCREEN_PERMISSIONS, s.id, true); }
            @Override public void onRemove(McpServerEntity s) {
                new MaterialAlertDialogBuilder(McpManagerActivity.this)
                        .setTitle(BuiltinUiUxTools.SERVER_ID.equals(s.id) ? "Disable built-in tools?" : "Remove " + s.displayName + "?")
                        .setMessage(BuiltinUiUxTools.SERVER_ID.equals(s.id)
                                ? "Disables all built-in UI/UX tools for the AI Assistant."
                                : "Deletes server config, discovered tool permissions, and encrypted Keystore credentials.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Confirm", (d, w) -> repo.removeServer(s.id, () -> renderCurrent()))
                        .show();
            }
        });
        b.installedRecycler.setLayoutManager(new LinearLayoutManager(this));
        b.installedRecycler.setAdapter(adapter);
        b.btnInstalledImportJson.setOnClickListener(v -> McpDialogs.showImportJsonDialog(this, repo, this::renderCurrent));
        b.btnInstalledExportJson.setOnClickListener(v -> repo.listServers(list -> {
            String json = McpConfigIo.exportJson(list);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("mcp.json", json));
            Toast.makeText(this, "Copied secret-safe mcp.json to clipboard.", Toast.LENGTH_SHORT).show();
            McpDialogs.showTextOutputDialog(this, "Exported mcp.json (Secrets Redacted)", json);
        }));
        repo.listServers(list -> {
            adapter.submit(list);
            b.installedEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        });
    }

    // ------------------------------------------------------------------ 7. Available Tools
    private void renderTools(android.view.ViewGroup parent) {
        toolbar.setTitle("Available Tools");
        toolbar.setSubtitle("Remote MCP & Built-in UI/UX");
        McpScreenToolsBinding b = McpScreenToolsBinding.inflate(getLayoutInflater(), parent, true);
        McpAdapters.ToolsAdapter adapter = new McpAdapters.ToolsAdapter(new McpAdapters.ToolsAdapter.Listener() {
            @Override public void onToggle(McpToolPermissionEntity tool, boolean enabled) {
                repo.setToolEnabled(tool.serverId, tool.toolName, enabled, null);
            }
            @Override public void onRun(McpToolPermissionEntity tool) {
                McpDialogs.showToolRunnerDialog(McpManagerActivity.this, repo, tool);
            }
        });
        b.toolsRecycler.setLayoutManager(new LinearLayoutManager(this));
        b.toolsRecycler.setAdapter(adapter);

        Runnable reload = () -> repo.listServers(srvs -> {
            Map<String, String> names = new HashMap<String, String>();
            for (McpServerEntity s : srvs) names.put(s.id, s.displayName);
            repo.listAllTools(all -> {
                String q = toolsQuery.trim().toLowerCase(Locale.ROOT);
                ArrayList<McpToolPermissionEntity> filtered = new ArrayList<McpToolPermissionEntity>();
                for (McpToolPermissionEntity t : all) {
                    boolean isBuiltin = BuiltinUiUxTools.SERVER_ID.equals(t.serverId);
                    if (toolsFilterMode == 1 && !isBuiltin) continue;
                    if (toolsFilterMode == 2 && isBuiltin) continue;
                    if (!q.isEmpty() && !(t.toolName + " " + t.description).toLowerCase(Locale.ROOT).contains(q)) continue;
                    filtered.add(t);
                }
                adapter.submit(filtered, names);
                b.toolsEmpty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });

        if (toolsFilterMode == 1) b.chipToolsBuiltin.setChecked(true);
        else if (toolsFilterMode == 2) b.chipToolsRemote.setChecked(true);
        else b.chipToolsAll.setChecked(true);

        b.toolsFilterChips.setOnCheckedStateChangeListener((g, ids) -> {
            toolsFilterMode = b.chipToolsBuiltin.isChecked() ? 1 : b.chipToolsRemote.isChecked() ? 2 : 0;
            reload.run();
        });
        b.toolsSearchInput.setText(toolsQuery);
        b.toolsSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                toolsQuery = s == null ? "" : s.toString();
                reload.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        reload.run();
    }

    // ------------------------------------------------------------------ 8. Server Permissions
    private void renderPermissions(android.view.ViewGroup parent, String filterServerId) {
        toolbar.setTitle("Permissions");
        toolbar.setSubtitle("Explicit AI tool approvals");
        McpScreenPermissionsBinding b = McpScreenPermissionsBinding.inflate(getLayoutInflater(), parent, true);
        repo.listServers(srvs -> repo.listAllTools(tools -> {
            b.permsListContainer.removeAllViews();
            for (McpServerEntity s : srvs) {
                if (filterServerId != null && !filterServerId.isEmpty() && !filterServerId.equals(s.id)) continue;
                MaterialCardView card = new MaterialCardView(this);
                card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.mcp_surface));
                card.setStrokeColor(ContextCompat.getColor(this, R.color.mcp_stroke));
                card.setStrokeWidth(dp(1));
                card.setRadius(dp(14));
                LinearLayout inner = new LinearLayout(this);
                inner.setOrientation(LinearLayout.VERTICAL);
                inner.setPadding(dp(14), dp(12), dp(14), dp(12));

                MaterialSwitch master = new MaterialSwitch(this);
                master.setText(s.displayName + " (Allow server in AI)");
                master.setTextColor(ContextCompat.getColor(this, R.color.mcp_fg));
                master.setChecked(s.enabled);
                master.setMinHeight(dp(48));
                master.setOnCheckedChangeListener((btn, checked) -> repo.setServerEnabled(s.id, checked, null));
                inner.addView(master);

                for (McpToolPermissionEntity t : tools) {
                    if (!t.serverId.equals(s.id)) continue;
                    MaterialSwitch ts = new MaterialSwitch(this);
                    ts.setText(t.toolName + (t.destructiveHint ? "  [confirm]" : ""));
                    ts.setTextColor(ContextCompat.getColor(this, t.destructiveHint ? R.color.mcp_warn : R.color.mcp_muted));
                    ts.setTextSize(12.5f);
                    ts.setChecked(t.enabled);
                    ts.setMinHeight(dp(48));
                    ts.setOnCheckedChangeListener((btn, checked) -> repo.setToolEnabled(t.serverId, t.toolName, checked, null));
                    inner.addView(ts);
                }
                card.addView(inner);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = dp(10);
                b.permsListContainer.addView(card, lp);
            }
        }));
    }

    // ------------------------------------------------------------------ 9. Connection Diagnostics
    private void renderDiagnostics(android.view.ViewGroup parent) {
        toolbar.setTitle("Diagnostics");
        toolbar.setSubtitle("Redacted event log");
        McpScreenDiagnosticsBinding b = McpScreenDiagnosticsBinding.inflate(getLayoutInflater(), parent, true);
        McpAdapters.DiagnosticsAdapter adapter = new McpAdapters.DiagnosticsAdapter();
        b.diagRecycler.setLayoutManager(new LinearLayoutManager(this));
        b.diagRecycler.setAdapter(adapter);

        Runnable load = () -> repo.listRecentDiagnostics(80, list -> {
            adapter.submit(list);
            b.diagEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        });
        b.btnDiagRunCheck.setOnClickListener(v -> {
            McpHealthCheckWorker.enqueueImmediateCheck(this);
            Toast.makeText(this, "Queued WorkManager MCP health check.", Toast.LENGTH_SHORT).show();
            load.run();
        });
        b.btnDiagClear.setOnClickListener(v -> repo.clearDiagnostics(load));
        b.btnDiagCopy.setOnClickListener(v -> repo.listRecentDiagnostics(50, list -> {
            StringBuilder sb = new StringBuilder("Pocket IDE MCP Diagnostics (Redacted)\n");
            for (McpDiagnosticEntity d : list) {
                sb.append(d.success ? "[OK] " : "[ERR] ").append(d.serverName).append(" ")
                        .append(d.eventType).append(": ").append(McpRedactor.redact(d.message)).append("\n");
            }
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("MCP Diagnostics", sb.toString()));
            Toast.makeText(this, "Copied redacted diagnostics report.", Toast.LENGTH_SHORT).show();
        }));
        load.run();
    }

    // ------------------------------------------------------------------ 10. Runtime Manager
    private void renderRuntimes(android.view.ViewGroup parent) {
        toolbar.setTitle("Runtime Manager");
        toolbar.setSubtitle("Android compatibility & dependencies");
        McpScreenRuntimesBinding b = McpScreenRuntimesBinding.inflate(getLayoutInflater(), parent, true);
        Runnable inspect = () -> repo.executor().execute(() -> {
            List<McpRuntimeManager.RuntimeStatus> statuses = McpRuntimeManager.inspect(this);
            repo.postMain(() -> {
                b.runtimeListContainer.removeAllViews();
                for (McpRuntimeManager.RuntimeStatus rt : statuses) {
                    MaterialCardView card = new MaterialCardView(this);
                    card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.mcp_surface));
                    card.setStrokeColor(ContextCompat.getColor(this, R.color.mcp_stroke));
                    card.setStrokeWidth(dp(1));
                    card.setRadius(dp(14));
                    LinearLayout inner = new LinearLayout(this);
                    inner.setOrientation(LinearLayout.VERTICAL);
                    inner.setPadding(dp(14), dp(12), dp(14), dp(12));

                    TextView title = new TextView(this);
                    title.setText((rt.available ? "AVAILABLE · " : "MISSING / N/A · ") + rt.name);
                    title.setTextColor(ContextCompat.getColor(this, rt.available ? R.color.mcp_success : R.color.mcp_warn));
                    title.setTextSize(13.5f);
                    title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    inner.addView(title);

                    TextView detail = new TextView(this);
                    detail.setText(rt.detail + "\nSize: " + rt.estimatedSize + " · Licence: " + rt.licence
                            + "\nSource: " + rt.source + "\nPermissions: " + rt.permissions);
                    detail.setTextColor(ContextCompat.getColor(this, R.color.mcp_muted));
                    detail.setTextSize(12);
                    detail.setPadding(0, dp(4), 0, 0);
                    inner.addView(detail);

                    card.addView(inner);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                    lp.bottomMargin = dp(10);
                    b.runtimeListContainer.addView(card, lp);
                }
            });
        });
        b.btnRuntimeRecheck.setOnClickListener(v -> inspect.run());
        inspect.run();
    }

    // ------------------------------------------------------------------ 11. Resources & Prompts Browser
    private void renderBrowser(android.view.ViewGroup parent, String targetServerId) {
        toolbar.setTitle("Resources & Prompts");
        toolbar.setSubtitle("Live MCP browser");
        McpScreenBrowserBinding b = McpScreenBrowserBinding.inflate(getLayoutInflater(), parent, true);
        if (targetServerId != null && !targetServerId.isEmpty()) browserServerId = targetServerId;

        final McpRepository.BrowserSnapshot[] lastSnap = {new McpRepository.BrowserSnapshot()};
        Runnable renderList = () -> {
            b.browserListContainer.removeAllViews();
            if (browserMode == 0) {
                if (lastSnap[0].resources.isEmpty()) {
                    b.browserListContainer.addView(makeInfoCard("No resources loaded", "Tap Refresh on a connected MCP server that exposes resources."));
                    return;
                }
                for (McpProtocol.ResourceInfo ri : lastSnap[0].resources) {
                    MaterialCardView card = makeClickableCard(ri.name, ri.uri + (ri.description.isEmpty() ? "" : "\n" + ri.description));
                    card.setOnClickListener(v -> {
                        Toast.makeText(this, "Reading " + ri.name + "…", Toast.LENGTH_SHORT).show();
                        repo.readResource(browserServerId, ri.uri, new McpCancellationToken(),
                                out -> McpDialogs.showTextOutputDialog(this, ri.name, out));
                    });
                    b.browserListContainer.addView(card, cardMarginLp());
                }
            } else {
                if (lastSnap[0].prompts.isEmpty()) {
                    b.browserListContainer.addView(makeInfoCard("No prompts loaded", "Tap Refresh on a connected MCP server that exposes prompt templates."));
                    return;
                }
                for (McpProtocol.PromptInfo pi : lastSnap[0].prompts) {
                    String meta = pi.description + (pi.arguments.isEmpty() ? "" : "\nArgs: " + pi.arguments.size());
                    MaterialCardView card = makeClickableCard(pi.name, meta);
                    card.setOnClickListener(v -> showPromptRunner(pi));
                    b.browserListContainer.addView(card, cardMarginLp());
                }
            }
        };

        Runnable fetch = () -> {
            b.browserStatusText.setText("Fetching resources and prompts…");
            repo.loadResourcesAndPrompts(browserServerId, new McpCancellationToken(), snap -> {
                lastSnap[0] = snap;
                if (!snap.error.isEmpty()) {
                    b.browserStatusText.setText("Error: " + snap.error);
                } else {
                    b.browserStatusText.setText(snap.resources.size() + " resource(s) · " + snap.prompts.size()
                            + " prompt(s) · " + snap.latencyMs + " ms");
                }
                renderList.run();
            });
        };

        if (browserMode == 1) b.chipBrowserPrompts.setChecked(true);
        else b.chipBrowserResources.setChecked(true);
        b.browserModeChips.setOnCheckedStateChangeListener((g, ids) -> {
            browserMode = b.chipBrowserPrompts.isChecked() ? 1 : 0;
            renderList.run();
        });
        b.btnBrowserRefresh.setOnClickListener(v -> fetch.run());

        repo.listServers(srvs -> {
            b.browserServerChips.removeAllViews();
            for (McpServerEntity s : srvs) {
                Chip c = new Chip(this);
                c.setText(s.displayName);
                c.setCheckable(true);
                c.setMinHeight(dp(48));
                c.setChecked(s.id.equals(browserServerId));
                c.setOnClickListener(v -> {
                    browserServerId = s.id;
                    fetch.run();
                });
                b.browserServerChips.addView(c);
            }
            fetch.run();
        });
    }

    private void showPromptRunner(McpProtocol.PromptInfo pi) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));
        Map<String, android.widget.EditText> inputs = new HashMap<String, android.widget.EditText>();
        for (McpProtocol.PromptArgument arg : pi.arguments) {
            android.widget.EditText et = new android.widget.EditText(this);
            et.setHint(arg.name + (arg.required ? " *" : "") + (arg.description.isEmpty() ? "" : " — " + arg.description));
            et.setMinHeight(dp(48));
            form.addView(et);
            inputs.put(arg.name, et);
        }
        if (pi.arguments.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("This prompt takes no arguments. Tap Render to fetch the template.");
            tv.setTextColor(ContextCompat.getColor(this, R.color.mcp_muted));
            form.addView(tv);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Prompt: " + pi.name)
                .setView(form)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Render", (d, w) -> {
                    JSONObject args = new JSONObject();
                    try {
                        for (Map.Entry<String, android.widget.EditText> e : inputs.entrySet()) {
                            String v = String.valueOf(e.getValue().getText()).trim();
                            if (!v.isEmpty()) args.put(e.getKey(), v);
                        }
                    } catch (Exception ignored) {}
                    repo.getPrompt(browserServerId, pi.name, args, new McpCancellationToken(),
                            out -> McpDialogs.showTextOutputDialog(this, "Prompt: " + pi.name, out));
                })
                .show();
    }

    // ------------------------------------------------------------------ 12. One-Tap UI/UX Audit
    private void renderAudit(android.view.ViewGroup parent) {
        toolbar.setTitle("UI/UX Audit");
        toolbar.setSubtitle("Powered by built-in offline tools");
        McpScreenAuditBinding b = McpScreenAuditBinding.inflate(getLayoutInflater(), parent, true);
        final String[] lastMarkdown = {""};
        final McpUiUxAuditEngine.AuditReport[] lastReport = {null};

        Runnable runAudit = () -> {
            b.auditHeadline.setText("Scanning…");
            b.auditFindingsContainer.removeAllViews();
            repo.executor().execute(() -> {
                McpUiUxAuditEngine.AuditReport report;
                if (!auditFileContent.isEmpty() && !auditFileName.isEmpty()) {
                    report = McpUiUxAuditEngine.auditSingle(auditFileName, auditFileContent);
                } else if (!projectDirPath.isEmpty()) {
                    report = McpUiUxAuditEngine.auditProject(new File(projectDirPath));
                } else {
                    report = McpUiUxAuditEngine.auditSingle("sample_layout.xml",
                            "<LinearLayout android:orientation=\"vertical\"><ImageButton android:layout_width=\"36dp\" android:layout_height=\"36dp\"/></LinearLayout>");
                }
                final McpUiUxAuditEngine.AuditReport finalRep = report;
                lastReport[0] = finalRep;
                lastMarkdown[0] = finalRep.toMarkdown();
                repo.postMain(() -> {
                    b.auditScoreBadge.setText(String.valueOf(finalRep.score));
                    int scoreCol = finalRep.score >= 85 ? R.color.mcp_success
                            : finalRep.score >= 60 ? R.color.mcp_warn : R.color.mcp_error;
                    b.auditScoreBadge.setTextColor(ContextCompat.getColor(this, scoreCol));
                    b.auditHeadline.setText(finalRep.targetLabel);
                    b.auditSummary.setText(finalRep.filesScanned + " file(s) · " + finalRep.issueCount
                            + " issue(s) · " + finalRep.warnCount + " warning(s) · " + finalRep.passCount + " pass");
                    b.auditFindingsContainer.removeAllViews();
                    for (McpUiUxAuditEngine.Finding f : finalRep.findings) {
                        int col = "issue".equals(f.severity) ? R.color.mcp_error
                                : "warn".equals(f.severity) ? R.color.mcp_warn : R.color.mcp_success;
                        String prefix = "issue".equals(f.severity) ? "ISSUE · " : "warn".equals(f.severity) ? "WARN · " : "PASS · ";
                        MaterialCardView card = makeClickableCard(prefix + f.fileLabel + " (" + f.toolName + ")", f.detail);
                        TextView titleView = (TextView) ((LinearLayout) card.getChildAt(0)).getChildAt(0);
                        titleView.setTextColor(ContextCompat.getColor(this, col));
                        b.auditFindingsContainer.addView(card, cardMarginLp());
                    }
                    b.btnAuditSendAi.setVisibility(View.VISIBLE);
                });
            });
        };

        b.btnAuditRun.setOnClickListener(v -> runAudit.run());
        b.btnAuditCopy.setOnClickListener(v -> {
            if (lastMarkdown[0].isEmpty()) return;
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("UI/UX Audit Report", lastMarkdown[0]));
                Toast.makeText(this, "Audit report copied.", Toast.LENGTH_SHORT).show();
            }
        });
        b.btnAuditSendAi.setVisibility(View.VISIBLE);
        b.btnAuditSendAi.setOnClickListener(v -> {
            String prompt = lastReport[0] != null
                    ? McpUiUxAuditEngine.formatAiPrompt(lastReport[0])
                    : lastMarkdown[0];
            if (prompt == null || prompt.trim().isEmpty()) {
                Toast.makeText(this, "Run UI/UX Audit first.", Toast.LENGTH_SHORT).show();
                return;
            }
            McpUiUxAuditEngine.setPendingAiPrompt(prompt);
            android.content.Intent back = new android.content.Intent(this, com.pockide.environment.MainActivity.class);
            back.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(back);
            finish();
        });
        runAudit.run();
    }

    private MaterialCardView makeInfoCard(String title, String body) {
        return makeClickableCard(title, body);
    }

    private MaterialCardView makeClickableCard(String title, String body) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.mcp_surface));
        card.setStrokeColor(ContextCompat.getColor(this, R.color.mcp_stroke));
        card.setStrokeWidth(dp(1));
        card.setRadius(dp(14));
        card.setClickable(true);
        card.setFocusable(true);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(ContextCompat.getColor(this, R.color.mcp_fg));
        tv.setTextSize(13.5f);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        inner.addView(tv);
        TextView bv = new TextView(this);
        bv.setText(body);
        bv.setTextColor(ContextCompat.getColor(this, R.color.mcp_muted));
        bv.setTextSize(12);
        bv.setPadding(0, dp(4), 0, 0);
        inner.addView(bv);
        card.addView(inner);
        return card;
    }

    private LinearLayout.LayoutParams cardMarginLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        return lp;
    }

    private void runConnectWithToast(McpServerEntity s) {
        Toast.makeText(this, "Connecting to " + s.displayName + "…", Toast.LENGTH_SHORT).show();
        repo.connectAndDiscover(s.id, new McpCancellationToken(), outcome -> {
            Toast.makeText(this, s.displayName + ": " + outcome.message, Toast.LENGTH_LONG).show();
            renderCurrent();
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
