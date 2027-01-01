package com.pockide.environment.mcp.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.pockide.environment.R;
import com.pockide.environment.mcp.McpConfigIo;
import com.pockide.environment.mcp.McpRepository;
import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.db.McpToolPermissionEntity;
import com.pockide.environment.mcp.transport.McpCancellationToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Reusable Material Design 3 dialogs for consent review, interactive schema-driven
 * tool invocation with syntax-highlighted JSON output viewer, and mcp.json import/export.
 */
final class McpDialogs {
    private McpDialogs() {}

    static void showInstallConsentDialog(Activity act, McpCatalogEntry entry, Runnable onConfirm) {
        StringBuilder sb = new StringBuilder();
        sb.append("Type: ").append(entry.entryKindLabel()).append("\n");
        sb.append("Transport: ").append(entry.transportType).append("\n");
        sb.append("Licence: ").append(entry.licence).append("\n");
        sb.append("Estimated size: ").append(entry.estimatedDownloadSize).append("\n");
        sb.append("Permissions: ").append(entry.requiredPermissions).append("\n\n");
        if (!entry.repositoryUrl.isEmpty()) {
            sb.append("Source: ").append(entry.repositoryUrl).append("\n\n");
        }
        if (entry.requiresRuntime) {
            sb.append("Note: This server requires an external runtime not bundled with Android. Pocket IDE will register the config as 'Runtime needed' rather than pretending it installed.\n\n");
        }
        sb.append("No binaries are downloaded or executed silently.");

        new MaterialAlertDialogBuilder(act)
                .setTitle("Review " + entry.name)
                .setMessage(sb.toString())
                .setNegativeButton("Cancel", null)
                .setPositiveButton(entry.requiresRuntime ? "Save Config" : "Add to Pocket IDE", (d, w) -> onConfirm.run())
                .show();
    }

    static void showToolRunnerDialog(Activity act, McpRepository repo, McpToolPermissionEntity tool) {
        boolean isBuiltin = BuiltinUiUxTools.SERVER_ID.equals(tool.serverId);
        BuiltinUiUxTools.Spec builtinSpec = isBuiltin ? BuiltinUiUxTools.findSpec(tool.toolName) : null;
        String defaultArgs = builtinSpec != null ? builtinSpec.defaultArgsJson : "{}";

        View root = LayoutInflater.from(act).inflate(R.layout.mcp_dialog_tool_runner, null, false);
        TextView descTv = root.findViewById(R.id.runner_tool_desc);
        Chip modeToggle = root.findViewById(R.id.runner_mode_toggle);
        LinearLayout formBox = root.findViewById(R.id.runner_form_container);
        TextInputLayout rawLayout = root.findViewById(R.id.runner_raw_json_layout);
        TextInputEditText rawInput = root.findViewById(R.id.runner_raw_json_input);
        TextView statusBadge = root.findViewById(R.id.runner_status_badge);
        TextView latencyBadge = root.findViewById(R.id.runner_latency_badge);
        View btnPretty = root.findViewById(R.id.runner_btn_pretty);
        View btnCopy = root.findViewById(R.id.runner_btn_copy);
        View btnClear = root.findViewById(R.id.runner_btn_clear);
        TextInputEditText filterInput = root.findViewById(R.id.runner_output_filter);
        TextView outputTv = root.findViewById(R.id.runner_output_text);

        descTv.setText(tool.description.isEmpty() ? "Invoke this MCP tool directly and inspect the live response." : tool.description);
        rawInput.setText(McpJsonViewer.prettyPrint(defaultArgs));

        JSONObject defaultObj;
        try { defaultObj = new JSONObject(defaultArgs); } catch (Exception e) { defaultObj = new JSONObject(); }

        final Map<String, FieldBinding> bindings = new HashMap<String, FieldBinding>();
        buildSchemaForm(act, formBox, tool.inputSchemaJson, defaultObj, bindings);

        final boolean[] rawMode = {bindings.isEmpty()};
        if (rawMode[0]) {
            formBox.setVisibility(View.GONE);
            rawLayout.setVisibility(View.VISIBLE);
            modeToggle.setText("No form fields");
            modeToggle.setEnabled(false);
        }

        modeToggle.setOnClickListener(v -> {
            if (!rawMode[0]) {
                rawInput.setText(McpJsonViewer.prettyPrint(collectFormJson(bindings).toString()));
                formBox.setVisibility(View.GONE);
                rawLayout.setVisibility(View.VISIBLE);
                modeToggle.setText("Form View");
                rawMode[0] = true;
            } else {
                try {
                    JSONObject parsed = new JSONObject(String.valueOf(rawInput.getText()).trim().isEmpty() ? "{}" : String.valueOf(rawInput.getText()));
                    applyJsonToForm(bindings, parsed);
                } catch (Exception e) {
                    Toast.makeText(act, "Fix JSON syntax before switching back to form view.", Toast.LENGTH_SHORT).show();
                    return;
                }
                rawLayout.setVisibility(View.GONE);
                formBox.setVisibility(View.VISIBLE);
                modeToggle.setText("Raw JSON");
                rawMode[0] = false;
            }
        });

        final String[] lastRawOutput = {""};
        final boolean[] prettyMode = {true};
        final Runnable renderOut = () -> {
            String src = lastRawOutput[0];
            if (src.isEmpty()) {
                outputTv.setText("Tap Execute to invoke this tool and inspect formatted JSON or text output.");
                return;
            }
            String display = prettyMode[0] ? McpJsonViewer.prettyPrint(src) : src;
            String q = filterInput.getText() == null ? "" : filterInput.getText().toString();
            CharSequence hi = McpJsonViewer.highlight(
                    display,
                    ContextCompat.getColor(act, R.color.mcp_primary),
                    ContextCompat.getColor(act, R.color.mcp_success),
                    ContextCompat.getColor(act, R.color.mcp_warn),
                    ContextCompat.getColor(act, R.color.mcp_error),
                    ContextCompat.getColor(act, R.color.mcp_warn_soft),
                    q
            );
            outputTv.setText(hi);
        };

        btnPretty.setOnClickListener(v -> {
            prettyMode[0] = !prettyMode[0];
            ((TextView) btnPretty).setText(prettyMode[0] ? "Pretty" : "Raw");
            renderOut.run();
        });
        btnCopy.setOnClickListener(v -> {
            String display = prettyMode[0] ? McpJsonViewer.prettyPrint(lastRawOutput[0]) : lastRawOutput[0];
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !display.isEmpty()) {
                cm.setPrimaryClip(ClipData.newPlainText(tool.toolName + " output", display));
                Toast.makeText(act, "Output copied.", Toast.LENGTH_SHORT).show();
            }
        });
        btnClear.setOnClickListener(v -> {
            lastRawOutput[0] = "";
            latencyBadge.setVisibility(View.GONE);
            statusBadge.setText("Idle");
            statusBadge.setTextColor(ContextCompat.getColor(act, R.color.mcp_muted));
            renderOut.run();
        });
        filterInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderOut.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        final McpCancellationToken[] activeToken = {null};
        AlertDialog dialog = new MaterialAlertDialogBuilder(act)
                .setTitle("Run " + tool.toolName)
                .setView(root)
                .setNegativeButton("Close / Cancel", (d, w) -> {
                    if (activeToken[0] != null) activeToken[0].cancel();
                })
                .setPositiveButton("Execute", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject parsed;
            if (rawMode[0]) {
                try {
                    String raw = String.valueOf(rawInput.getText()).trim();
                    parsed = new JSONObject(raw.isEmpty() ? "{}" : raw);
                } catch (Exception e) {
                    Toast.makeText(act, "Invalid JSON arguments: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
            } else {
                parsed = collectFormJson(bindings);
            }

            Runnable runNow = () -> {
                McpCancellationToken token = new McpCancellationToken();
                activeToken[0] = token;
                long t0 = System.currentTimeMillis();
                statusBadge.setText("Running…");
                statusBadge.setTextColor(ContextCompat.getColor(act, R.color.mcp_primary));
                latencyBadge.setVisibility(View.GONE);
                outputTv.setText("Invoking " + tool.toolName + "…");
                repo.executor().execute(() -> {
                    try {
                        String res = repo.callToolSync(tool.serverId, tool.toolName, parsed, token);
                        long ms = System.currentTimeMillis() - t0;
                        repo.postMain(() -> {
                            lastRawOutput[0] = res;
                            statusBadge.setText("OK");
                            statusBadge.setTextColor(ContextCompat.getColor(act, R.color.mcp_success));
                            latencyBadge.setText(ms + " ms");
                            latencyBadge.setVisibility(View.VISIBLE);
                            renderOut.run();
                        });
                    } catch (Exception e) {
                        long ms = System.currentTimeMillis() - t0;
                        repo.postMain(() -> {
                            lastRawOutput[0] = "Error: " + e.getMessage();
                            statusBadge.setText(token.isCancelled() ? "Cancelled" : "Error");
                            statusBadge.setTextColor(ContextCompat.getColor(act, token.isCancelled() ? R.color.mcp_warn : R.color.mcp_error));
                            latencyBadge.setText(ms + " ms");
                            latencyBadge.setVisibility(View.VISIBLE);
                            renderOut.run();
                        });
                    }
                });
            };
            if (tool.requireConfirmation) {
                new MaterialAlertDialogBuilder(act)
                        .setTitle("Confirm Tool Execution")
                        .setMessage("'" + tool.toolName + "' is marked as requiring confirmation.\n\nProceed?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Run Tool", (cd, cw) -> runNow.run())
                        .show();
            } else {
                runNow.run();
            }
        }));
        dialog.show();
    }

    static void showTextOutputDialog(Activity act, String title, String content) {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(act, 16), dp(act, 8), dp(act, 16), dp(act, 8));

        String pretty = McpJsonViewer.prettyPrint(content == null ? "" : content);
        TextView tv = new TextView(act);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11.5f);
        tv.setTextIsSelectable(true);
        tv.setText(McpJsonViewer.highlight(
                pretty,
                ContextCompat.getColor(act, R.color.mcp_primary),
                ContextCompat.getColor(act, R.color.mcp_success),
                ContextCompat.getColor(act, R.color.mcp_warn),
                ContextCompat.getColor(act, R.color.mcp_error),
                ContextCompat.getColor(act, R.color.mcp_warn_soft),
                ""
        ));
        androidx.core.widget.NestedScrollView sv = new androidx.core.widget.NestedScrollView(act);
        sv.addView(tv);
        root.addView(sv, new LinearLayout.LayoutParams(-1, dp(act, 300)));

        new MaterialAlertDialogBuilder(act)
                .setTitle(title)
                .setView(root)
                .setNeutralButton("Copy", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText(title, pretty));
                        Toast.makeText(act, "Copied.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setPositiveButton("Close", null)
                .show();
    }

    static void showImportJsonDialog(Activity act, McpRepository repo, Runnable onImported) {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(act, 16), dp(act, 8), dp(act, 16), dp(act, 8));

        TextView note = new TextView(act);
        note.setText("Paste standard mcp.json (mcpServers, servers, single server object, or array). Imported servers start disabled for safety.");
        note.setTextSize(12);
        note.setTextColor(ContextCompat.getColor(act, R.color.mcp_muted));
        root.addView(note);

        TextInputLayout til = new TextInputLayout(act);
        til.setHint("{\"mcpServers\": {...}}");
        TextInputEditText in = new TextInputEditText(act);
        in.setTypeface(Typeface.MONOSPACE);
        in.setTextSize(12);
        in.setMinLines(6);
        til.addView(in);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(act, 8);
        root.addView(til, lp);

        MaterialSwitch allowHttp = new MaterialSwitch(act);
        allowHttp.setText("Allow insecure plaintext HTTP/WS endpoints");
        allowHttp.setMinHeight(dp(act, 48));
        root.addView(allowHttp);

        AlertDialog dlg = new MaterialAlertDialogBuilder(act)
                .setTitle("Import mcp.json")
                .setView(root)
                .setNeutralButton("Paste", null)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Import", (d, w) -> {
                    String raw = String.valueOf(in.getText()).trim();
                    McpConfigIo.ImportResult res = McpConfigIo.parseImportJson(raw, allowHttp.isChecked());
                    if (!res.error.isEmpty()) {
                        Toast.makeText(act, res.error, Toast.LENGTH_LONG).show();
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
                    String msg = "Imported " + count + " server(s)." + (res.warnings.isEmpty() ? "" : "\n" + res.warnings.get(0));
                    Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                    if (onImported != null) onImported.run();
                })
                .show();
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(act);
                if (cs != null) in.setText(cs.toString());
            }
        });
    }

    private static final class FieldBinding {
        final String key;
        final String type;
        final EditText textInput;
        final MaterialSwitch boolSwitch;

        FieldBinding(String key, String type, EditText textInput, MaterialSwitch boolSwitch) {
            this.key = key;
            this.type = type;
            this.textInput = textInput;
            this.boolSwitch = boolSwitch;
        }
    }

    private static void buildSchemaForm(Activity act, LinearLayout container, String schemaJson,
                                        JSONObject defaults, Map<String, FieldBinding> bindings) {
        container.removeAllViews();
        try {
            JSONObject schema = new JSONObject(schemaJson == null || schemaJson.isEmpty() ? "{}" : schemaJson);
            JSONObject props = schema.optJSONObject("properties");
            if (props == null || props.length() == 0) return;

            Set<String> required = new HashSet<String>();
            JSONArray reqArr = schema.optJSONArray("required");
            if (reqArr != null) {
                for (int i = 0; i < reqArr.length(); i++) required.add(reqArr.optString(i, ""));
            }

            Iterator<String> it = props.keys();
            while (it.hasNext()) {
                String key = it.next();
                JSONObject spec = props.optJSONObject(key);
                if (spec == null) continue;
                String type = spec.optString("type", "string");
                String desc = spec.optString("description", "");
                String label = key + (required.contains(key) ? " *" : "") + (desc.isEmpty() ? "" : " — " + desc);

                if ("boolean".equalsIgnoreCase(type)) {
                    MaterialSwitch sw = new MaterialSwitch(act);
                    sw.setText(label);
                    sw.setMinHeight(dp(act, 48));
                    sw.setChecked(defaults.optBoolean(key, false));
                    container.addView(sw);
                    bindings.put(key, new FieldBinding(key, type, null, sw));
                } else {
                    TextInputLayout til = new TextInputLayout(act);
                    til.setHint(label);
                    TextInputEditText et = new TextInputEditText(act);
                    et.setTextSize(12.5f);
                    et.setMinHeight(dp(act, 48));
                    if ("number".equalsIgnoreCase(type) || "integer".equalsIgnoreCase(type)) {
                        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
                    } else if ("object".equalsIgnoreCase(type) || "array".equalsIgnoreCase(type)) {
                        et.setTypeface(Typeface.MONOSPACE);
                        et.setMinLines(2);
                    } else if (key.toLowerCase(java.util.Locale.ROOT).matches(".*(code|xml|html|css|source|json).*")) {
                        et.setTypeface(Typeface.MONOSPACE);
                        et.setMinLines(3);
                    }
                    if (defaults.has(key)) et.setText(String.valueOf(defaults.opt(key)));
                    til.addView(et);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                    lp.bottomMargin = dp(act, 8);
                    container.addView(til, lp);
                    bindings.put(key, new FieldBinding(key, type, et, null));
                }
            }
        } catch (Exception ignored) {}
    }

    private static JSONObject collectFormJson(Map<String, FieldBinding> bindings) {
        JSONObject out = new JSONObject();
        for (FieldBinding fb : bindings.values()) {
            try {
                if (fb.boolSwitch != null) {
                    out.put(fb.key, fb.boolSwitch.isChecked());
                } else if (fb.textInput != null) {
                    String v = String.valueOf(fb.textInput.getText()).trim();
                    if (v.isEmpty()) continue;
                    if ("integer".equalsIgnoreCase(fb.type)) out.put(fb.key, Long.parseLong(v));
                    else if ("number".equalsIgnoreCase(fb.type)) out.put(fb.key, Double.parseDouble(v));
                    else if ("object".equalsIgnoreCase(fb.type)) out.put(fb.key, new JSONObject(v));
                    else if ("array".equalsIgnoreCase(fb.type)) out.put(fb.key, new JSONArray(v));
                    else out.put(fb.key, v);
                }
            } catch (Exception ignored) {
                try { out.put(fb.key, fb.textInput == null ? "" : String.valueOf(fb.textInput.getText())); } catch (Exception ignored2) {}
            }
        }
        return out;
    }

    private static void applyJsonToForm(Map<String, FieldBinding> bindings, JSONObject obj) {
        for (FieldBinding fb : bindings.values()) {
            if (!obj.has(fb.key)) continue;
            if (fb.boolSwitch != null) fb.boolSwitch.setChecked(obj.optBoolean(fb.key, false));
            else if (fb.textInput != null) fb.textInput.setText(String.valueOf(obj.opt(fb.key)));
        }
    }

    private static int dp(Activity act, int v) {
        return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
    }
}
