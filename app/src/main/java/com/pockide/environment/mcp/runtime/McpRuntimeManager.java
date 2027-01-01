package com.pockide.environment.mcp.runtime;

import android.content.Context;
import android.os.Build;

import com.pockide.environment.mcp.transport.McpProtocol;
import com.pockide.environment.mcp.transport.StdioMcpTransport;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Inspects real Android device runtime availability for local STDIO / bridge MCP servers.
 * Never fakes availability, never silently downloads binaries, and never executes arbitrary code.
 */
public final class McpRuntimeManager {
    public static final class RuntimeStatus {
        public final String id;
        public final String name;
        public final boolean available;
        public final String source;
        public final String detail;
        public final String estimatedSize;
        public final String licence;
        public final String permissions;

        public RuntimeStatus(String id, String name, boolean available, String source,
                             String detail, String estimatedSize, String licence, String permissions) {
            this.id = id;
            this.name = name;
            this.available = available;
            this.source = source;
            this.detail = detail;
            this.estimatedSize = estimatedSize;
            this.licence = licence;
            this.permissions = permissions;
        }
    }

    private McpRuntimeManager() {}

    public static File runtimesDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "mcp_runtimes");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static List<RuntimeStatus> inspect(Context ctx) {
        ArrayList<RuntimeStatus> list = new ArrayList<RuntimeStatus>();
        String abis = Build.SUPPORTED_ABIS == null ? "unknown" : Arrays.toString(Build.SUPPORTED_ABIS);

        boolean nodeFound = findExecutable("node") != null || findManagedBinary(ctx, "node") != null;
        boolean npxFound = findExecutable("npx") != null || findManagedBinary(ctx, "npx") != null;
        boolean browserFound = findExecutable("chromium") != null || findExecutable("google-chrome") != null;
        boolean penpotLocalUp = isLocalPortOpen(4401, 250);

        list.add(new RuntimeStatus(
                "pocketide-http",
                "Streamable HTTP / SSE / WebSocket Engine",
                true,
                "Built-in native Java 11 + OkHttp 4.10.0",
                "Active & ready on Android API " + Build.VERSION.SDK_INT + " (" + abis + "). No extra runtime needed.",
                "0 KB (bundled)",
                "Apache-2.0 (OkHttp)",
                "INTERNET"
        ));
        list.add(new RuntimeStatus(
                "official-java-sdk",
                "Official MCP Java SDK (" + McpProtocol.OFFICIAL_SDK_VERSION + ")",
                false,
                McpProtocol.OFFICIAL_SDK_REPO,
                McpProtocol.OFFICIAL_SDK_STATUS,
                "Not bundled (incompatible JVM baseline)",
                "MIT",
                "None"
        ));
        list.add(new RuntimeStatus(
                "nodejs",
                "Node.js Runtime (for Playwright & shadcn STDIO)",
                nodeFound,
                "User-managed runtime or external bridge host",
                nodeFound
                        ? "Executable detected on PATH / managed directory."
                        : "Not installed on Android by default. Required to run @playwright/mcp or shadcn MCP locally. Alternative: run on a desktop/Termux host and bridge via HTTP/SSE.",
                "~55-90 MB (user-managed)",
                "MIT (Node.js)",
                "Local process execution (requires explicit user consent)"
        ));
        list.add(new RuntimeStatus(
                "npx",
                "npm / npx Package Runner",
                npxFound,
                "User-managed runtime",
                npxFound
                        ? "npx detected."
                        : "Not available in Android sandbox. Do not assume npm/npx commands execute directly without a user-managed Node.js environment.",
                "Included with Node.js",
                "Artistic-2.0 (npm)",
                "Network + local storage on host"
        ));
        list.add(new RuntimeStatus(
                "chromium",
                "Headless Browser Binaries (Playwright)",
                browserFound,
                "https://github.com/microsoft/playwright-mcp",
                browserFound
                        ? "Browser binary detected."
                        : "Missing. Playwright browser binaries are ~150-300 MB and normally run on desktop Linux/macOS/Windows hosts rather than inside Android app sandboxes.",
                "~150-300 MB",
                "BSD-3-Clause / Apache-2.0",
                "Browser automation permissions on host"
        ));
        list.add(new RuntimeStatus(
                "penpot-local",
                "Penpot Local Session (localhost:4401)",
                penpotLocalUp,
                "https://github.com/penpot/penpot-mcp",
                penpotLocalUp
                        ? "Local port 4401 is accepting TCP connections. Run Test & Connect to verify the MCP handshake."
                        : "Port 4401 is not listening on this device. Use the hosted endpoint https://design.penpot.app/mcp/stream with an active Penpot browser session + MCP plugin.",
                "0 KB (external session)",
                "MPL-2.0",
                "Local loopback HTTP"
        ));
        return list;
    }

    public static StdioMcpTransport.RuntimeAdapter createDefaultStdioAdapter(final Context ctx) {
        return new StdioMcpTransport.RuntimeAdapter() {
            @Override
            public String checkAvailability(String command) {
                if (command == null || command.trim().isEmpty()) {
                    return "No executable command specified.";
                }
                File managed = findManagedBinary(ctx, command.trim());
                String pathBin = findExecutable(command.trim());
                if (managed == null && pathBin == null) {
                    return "Required runtime '" + command.trim()
                            + "' is not installed in this Android environment. Android does not bundle Node.js, npm, or npx. "
                            + "Run the server on a desktop/Termux host and bridge it over Streamable HTTP or SSE, then add its URL.";
                }
                return null;
            }

            @Override
            public Process launch(String command, List<String> args) throws Exception {
                File managed = findManagedBinary(ctx, command.trim());
                String bin = managed != null ? managed.getAbsolutePath() : findExecutable(command.trim());
                if (bin == null) {
                    throw new McpProtocol.McpException("Runtime binary missing: " + command, 0, false, false, false, true);
                }
                ArrayList<String> cmd = new ArrayList<String>();
                cmd.add(bin);
                if (args != null) cmd.addAll(args);
                return new ProcessBuilder(cmd).redirectErrorStream(false).start();
            }
        };
    }

    public static File findManagedBinary(Context ctx, String name) {
        if (ctx == null || name == null || name.isEmpty()) return null;
        if (name.contains("/") || name.contains("..")) return null;
        File dir = runtimesDir(ctx);
        File candidate = new File(dir, name);
        return candidate.isFile() && candidate.canExecute() ? candidate : null;
    }

    public static String findExecutable(String name) {
        if (name == null || name.trim().isEmpty()) return null;
        String clean = name.trim();
        if (clean.contains("..")) return null;
        if (clean.startsWith("/")) {
            File f = new File(clean);
            return f.isFile() && f.canExecute() ? f.getAbsolutePath() : null;
        }
        String path = System.getenv("PATH");
        if (path == null || path.isEmpty()) return null;
        for (String p : path.split(":")) {
            if (p == null || p.isEmpty()) continue;
            File f = new File(p, clean);
            if (f.isFile() && f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    public static boolean isLocalPortOpen(int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), timeoutMs);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
