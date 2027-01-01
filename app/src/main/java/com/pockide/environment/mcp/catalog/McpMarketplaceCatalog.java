package com.pockide.environment.mcp.catalog;

import com.pockide.environment.mcp.transport.McpProtocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Curated Pocket IDE MCP Marketplace catalogue.
 * Only uses verified official repositories and real documented endpoints — never fabricates URLs.
 */
public final class McpMarketplaceCatalog {
    public static final String CAT_ALL = "All";
    public static final String CAT_UI_UX = "UI/UX Design";
    public static final String CAT_FRONTEND = "Frontend Development";
    public static final String CAT_BACKEND = "Backend Development";
    public static final String CAT_ANDROID = "Android Development";
    public static final String CAT_BROWSER = "Browser Automation";
    public static final String CAT_ACCESSIBILITY = "Accessibility";
    public static final String CAT_DOCS = "Documentation";
    public static final String CAT_TESTING = "Testing";
    public static final String CAT_DATABASE = "Database";
    public static final String CAT_PRODUCTIVITY = "Productivity";
    public static final String CAT_CUSTOM = "Custom Integrations";

    public static final List<String> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            CAT_ALL,
            CAT_UI_UX,
            CAT_FRONTEND,
            CAT_BACKEND,
            CAT_ANDROID,
            CAT_BROWSER,
            CAT_ACCESSIBILITY,
            CAT_DOCS,
            CAT_TESTING,
            CAT_DATABASE,
            CAT_PRODUCTIVITY,
            CAT_CUSTOM
    ));

    private static final List<McpCatalogEntry> ENTRIES = Collections.unmodifiableList(Arrays.asList(
            new McpCatalogEntry(
                    "pocketide-uiux-builtin",
                    "Pocket IDE UI/UX Toolkit",
                    "palette",
                    "Built-in offline accessibility auditor, WCAG 2.1 contrast checker, typography scale advisor, design token manager, XML/HTML/CSS/Java static analyzer.",
                    CAT_UI_UX,
                    McpCatalogEntry.KIND_NATIVE_BUILTIN,
                    "",
                    "Included with Pocket IDE",
                    "Pre-installed native Java tools (no download required)",
                    "builtin",
                    "",
                    "",
                    "",
                    new String[0],
                    "None — runs 100% offline on device",
                    "none",
                    new String[]{"None (zero external dependencies)"},
                    "Android (all supported versions, offline)",
                    "Enable individual tools in Server Permissions or run them directly from Available Tools.",
                    new String[]{
                            "WCAG 2.1 contrast checking",
                            "XML layout & Android Material 3 guidance",
                            "HTML validation & CSS inspection",
                            "Design token JSON manager",
                            "Responsive & spacing audits",
                            "Java static source analysis"
                    },
                    "Static inspection only — does not render a Chromium browser or live Penpot canvas.",
                    "0 KB (built-in)",
                    "None (local project read only when selected)",
                    false,
                    false
            ),
            new McpCatalogEntry(
                    "playwright-mcp",
                    "Playwright MCP",
                    "browser",
                    "Browser automation, interactive end-to-end testing, accessibility snapshots, screenshots, and responsive viewport testing powered by Playwright.",
                    CAT_BROWSER,
                    McpCatalogEntry.KIND_STDIO_MCP,
                    "https://github.com/microsoft/playwright-mcp",
                    "Apache-2.0",
                    "npm package (@playwright/mcp) executed over STDIO via Node.js",
                    McpProtocol.TRANSPORT_STDIO,
                    "",
                    "",
                    "npx",
                    new String[]{"@playwright/mcp@latest"},
                    "None by default",
                    "none",
                    new String[]{
                            "Node.js runtime (v18+)",
                            "npm / npx package runner",
                            "Chromium / browser binaries (~150-300 MB)"
                    },
                    "Desktop (macOS/Windows/Linux) or remote bridge host. Android requires a user-managed HTTP/SSE bridge or compatible external runtime.",
                    "Install on a desktop/server with Node.js using `npx @playwright/mcp@latest`, or bridge it over Streamable HTTP / SSE and configure its URL in Add Custom MCP Server.",
                    new String[]{
                            "Navigate & interact with web pages",
                            "Capture screenshots & accessibility trees",
                            "Responsive viewport testing",
                            "Automated browser assertions"
                    },
                    "Cannot execute directly inside standard Android without a bundled/user-managed Node.js runtime and browser binaries.",
                    "~200-350 MB (package + browser binaries on host)",
                    "Network & local runtime execution (user-managed only)",
                    true,
                    true
            ),
            new McpCatalogEntry(
                    "shadcn-mcp",
                    "shadcn MCP",
                    "components",
                    "UI component discovery, registry browsing, and component installation workflows for shadcn/ui projects.",
                    CAT_FRONTEND,
                    McpCatalogEntry.KIND_STDIO_MCP,
                    "https://github.com/shadcn-ui/ui",
                    "MIT",
                    "Node.js / npm package executed over STDIO inside a compatible web project",
                    McpProtocol.TRANSPORT_STDIO,
                    "",
                    "",
                    "npx",
                    new String[]{"shadcn@latest", "mcp"},
                    "None for public registries (optional token for private registries)",
                    "none",
                    new String[]{
                            "Node.js runtime (v18+)",
                            "npm / npx package runner",
                            "Existing compatible frontend project (components.json)"
                    },
                    "Desktop or external Node.js environment. On Android, connect via a user-managed HTTP/SSE bridge.",
                    "Run `npx shadcn@latest mcp` inside your web project on a supported Node.js host or expose it via an authenticated Streamable HTTP bridge.",
                    new String[]{
                            "Browse UI component registries",
                            "Retrieve component source & dependencies",
                            "Install components into React/Tailwind projects"
                    },
                    "Requires Node.js and a compatible web project. Android does not provide npx natively.",
                    "~40-80 MB (npm package cache on host)",
                    "Project read/write on host where executed",
                    true,
                    true
            ),
            new McpCatalogEntry(
                    "penpot-mcp",
                    "Penpot MCP",
                    "design",
                    "Design inspection, layer analysis, design modification, and design-to-code workflows connected directly to your Penpot design files.",
                    CAT_UI_UX,
                    McpCatalogEntry.KIND_REMOTE_HTTP_MCP,
                    "https://github.com/penpot/penpot-mcp",
                    "MPL-2.0",
                    "Remote Streamable HTTP endpoint or self-hosted local server (no Android runtime required for remote mode)",
                    McpProtocol.TRANSPORT_HTTP,
                    "https://design.penpot.app/mcp/stream",
                    "http://localhost:4401/mcp",
                    "",
                    new String[0],
                    "Verified: Penpot MCP Key (Bearer Authorization header or ?userToken= query parameter) or OAuth 2.0 PKCE. Requires an active Penpot browser session with the MCP plugin running.",
                    "bearer",
                    new String[]{
                            "Penpot account (hosted) OR local Penpot MCP server on port 4401",
                            "Active Penpot browser tab with MCP plugin connected to your target design file"
                    },
                    "Android (Remote Streamable HTTP) & Desktop/Localhost (http://localhost:4401/mcp)",
                    "1. Open Penpot and enable Integrations -> MCP Server to generate your MCP Key (or use OAuth where supported).\n2. Open the target design file and start the Penpot MCP plugin.\n3. Add your MCP Key in Authentication (stored encrypted in Android Keystore via Authorization: Bearer header; query ?userToken= is also supported if required).\n4. Tap Test & Connect.",
                    new String[]{
                            "Inspect design structure, layers, and tokens",
                            "Modify design properties & styles",
                            "Design-to-code export workflows",
                            "Query active design file context"
                    },
                    "Remote and local calls require an active Penpot browser session with the MCP plugin running. Hosted MCP key does not expire until revoked manually — rotate if shared.",
                    "0 KB (remote HTTP client built into Pocket IDE)",
                    "INTERNET (HTTPS to design.penpot.app or local loopback)",
                    false,
                    true
            ),
            new McpCatalogEntry(
                    "context7-mcp",
                    "Context7",
                    "docs",
                    "Up-to-date framework, SDK, and library documentation fetched on demand to reduce stale API guesses during coding.",
                    CAT_DOCS,
                    McpCatalogEntry.KIND_REMOTE_HTTP_MCP,
                    "https://github.com/upstash/context7",
                    "MIT (MCP server wrapper; hosted crawling/indexing backend is proprietary)",
                    "Remote Streamable HTTP endpoint (hosted by Upstash) — works directly on Android with zero local runtime",
                    McpProtocol.TRANSPORT_HTTP,
                    "https://mcp.context7.com/mcp",
                    "",
                    "",
                    new String[0],
                    "Optional API key (keyless free access available with lower rate limits). Bearer API key via Authorization header increases limits. OAuth endpoint: https://mcp.context7.com/mcp/oauth",
                    "bearer",
                    new String[]{
                            "Active internet connection",
                            "Optional Context7 API key from context7.com/dashboard for higher rate limits"
                    },
                    "Android (Streamable HTTP), Desktop, Cloud",
                    "1. Install to add https://mcp.context7.com/mcp.\n2. Optionally paste your Context7 API key in Authentication (stored encrypted in Android Keystore).\n3. Tap Test & Connect to discover resolve-library-id and query-docs tools, then approve which tools the AI Assistant can invoke.",
                    new String[]{
                            "Resolve library & framework IDs",
                            "Fetch up-to-date docs and code examples",
                            "Query Android, Java, React, CSS & cloud SDK references"
                    },
                    "Hosted-service dependency: relies on Upstash's remote proprietary documentation index. Keyless usage has strict rate limits; offline usage is unavailable.",
                    "0 KB (remote HTTP client built into Pocket IDE)",
                    "INTERNET (HTTPS to mcp.context7.com)",
                    false,
                    true
            ),
            new McpCatalogEntry(
                    "ui-ux-pro-max-skill",
                    "UI UX Pro Max",
                    "skill",
                    "Downloadable AI design intelligence skill pack covering design systems, typography pairings, color palettes, and UI/UX recommendations. Classified accurately as an AI skill, NOT an MCP server.",
                    CAT_UI_UX,
                    McpCatalogEntry.KIND_DOWNLOADABLE_SKILL,
                    "https://github.com/nextlevelbuilder/ui-ux-pro-max-skill",
                    "Check official repository LICENSE before redistribution",
                    "Reference / downloadable prompt & skill pack (not an MCP transport)",
                    "none",
                    "",
                    "",
                    "",
                    new String[0],
                    "None",
                    "none",
                    new String[]{"Compatible AI prompt/skill loader (optional)"},
                    "Cross-platform markdown / AI skill files",
                    "Open the official repository to inspect licence and download prompt guidelines manually into your project's AI instructions (CLAUDE.md / AGENTS.md). Do not register this as an HTTP/STDIO MCP server.",
                    new String[]{
                            "Design system guidance",
                            "Typography & color palette suggestions",
                            "UI/UX review checklists"
                    },
                    "Not an MCP server — cannot respond to JSON-RPC initialize or tools/list calls. Pocket IDE keeps it cleanly separated from live MCP servers.",
                    "Varies (small markdown/template repository)",
                    "None (user-initiated reference download only)",
                    false,
                    false
            ),
            new McpCatalogEntry(
                    "axe-core",
                    "axe-core",
                    "accessibility",
                    "Industry-standard WCAG accessibility rules engine for automated HTML and web UI audits. Classified accurately as an embedded testing library, NOT an MCP server.",
                    CAT_ACCESSIBILITY,
                    McpCatalogEntry.KIND_EMBEDDED_LIBRARY,
                    "https://github.com/dequelabs/axe-core",
                    "MPL-2.0",
                    "Embedded JavaScript library inside web tests or Playwright/browser harnesses",
                    "none",
                    "",
                    "",
                    "",
                    new String[0],
                    "None",
                    "none",
                    new String[]{"Web project or browser test runner (e.g. Jest/Playwright)"},
                    "Web browsers, Node.js test suites, WebView test harnesses",
                    "Add `axe-core` to your web project's devDependencies and run checks during tests. For offline Android XML & HTML accessibility checks without Node.js, use Pocket IDE's built-in `inspect_accessibility` tool.",
                    new String[]{
                            "Automated WCAG 2.0/2.1/2.2 checks",
                            "ARIA & role validation",
                            "Color contrast & label rules"
                    },
                    "Not an MCP server — it is a JavaScript testing library that runs inside a browser/DOM context.",
                    "~500 KB JS bundle (when added to a web project)",
                    "None inside Pocket IDE",
                    false,
                    false
            ),
            new McpCatalogEntry(
                    "storybook",
                    "Storybook",
                    "storybook",
                    "Interactive component workshop for developing, previewing, documenting, and testing isolated UI components. Classified accurately as a project integration, NOT a standalone MCP server.",
                    CAT_TESTING,
                    McpCatalogEntry.KIND_PROJECT_INTEGRATION,
                    "https://github.com/storybookjs/storybook",
                    "MIT",
                    "Project-level frontend integration (npm package inside your web app)",
                    "none",
                    "",
                    "",
                    "",
                    new String[0],
                    "None locally",
                    "none",
                    new String[]{"Node.js runtime", "Compatible React/Vue/Angular/Web Components project"},
                    "Web / Node.js development environments",
                    "Integrate Storybook inside your web project repository (`npx storybook@latest init`) on a Node.js host. It is not a remote MCP server endpoint.",
                    new String[]{
                            "Isolated UI component previews",
                            "Auto-generated component docs",
                            "Interactive visual & accessibility testing"
                    },
                    "Not an MCP server — requires a Node.js dev server and frontend project build toolchain.",
                    "~150-250 MB node_modules inside web project",
                    "None inside Pocket IDE",
                    true,
                    false
            ),
            new McpCatalogEntry(
                    "pocketide-android-local-guide",
                    "Android Material 3 Inspector",
                    "android",
                    "Native offline Android XML layout, Material Design 3 guidance, and Java static analysis suite built right into Pocket IDE.",
                    CAT_ANDROID,
                    McpCatalogEntry.KIND_NATIVE_BUILTIN,
                    "",
                    "Included with Pocket IDE",
                    "Pre-installed native Java integration",
                    "builtin",
                    "",
                    "",
                    "",
                    new String[0],
                    "None — runs 100% locally",
                    "none",
                    new String[]{"None"},
                    "Android (offline)",
                    "Available immediately under Available Tools and Server Permissions.",
                    new String[]{
                            "XML layout nesting & touch target checks",
                            "Material 3 component guidance",
                            "Java source static analysis"
                    },
                    "Advisory static analysis — does not replace full Android Lint or device profiling.",
                    "0 KB (built-in)",
                    "None",
                    false,
                    false
            ),
            new McpCatalogEntry(
                    "supabase-mcp",
                    "Supabase MCP",
                    "database",
                    "Connect directly to Supabase projects to inspect schemas, query Postgres tables, manage migrations, check logs, and generate TypeScript types.",
                    CAT_DATABASE,
                    McpCatalogEntry.KIND_REMOTE_HTTP_MCP,
                    "https://github.com/supabase-community/supabase-mcp",
                    "Apache-2.0",
                    "Remote Streamable HTTP endpoint (hosted by Supabase) — works directly on Android with zero local runtime",
                    McpProtocol.TRANSPORT_HTTP,
                    "https://mcp.supabase.com/mcp",
                    "",
                    "",
                    new String[0],
                    "OAuth 2.0 PKCE or Supabase Personal Access Token (Bearer header). Always scope to a non-production project when testing.",
                    "bearer",
                    new String[]{
                            "Supabase account and project",
                            "Internet connection (HTTPS)"
                    },
                    "Android (Remote Streamable HTTP), Desktop, Cloud",
                    "1. Install to add https://mcp.supabase.com/mcp.\n2. Open Authentication and sign in via OAuth PKCE or paste a Supabase Personal Access Token (stored encrypted in Android Keystore).\n3. Tap Test & Connect and approve only the specific database tools you need.",
                    new String[]{
                            "Inspect database schemas & tables",
                            "Run SQL queries & manage migrations",
                            "Inspect Edge Functions & project logs",
                            "Generate types & project config"
                    },
                    "Hosted endpoint requires a Supabase account and internet access. Write/migration tools modify real database state — keep confirmation prompts enabled.",
                    "0 KB (remote HTTP client built into Pocket IDE)",
                    "INTERNET (HTTPS to mcp.supabase.com)",
                    false,
                    true
            ),
            new McpCatalogEntry(
                    "github-mcp-server",
                    "GitHub MCP Server",
                    "backend",
                    "GitHub's official MCP server for browsing repositories, reading code, searching issues/PRs, inspecting Actions runs, and creating commits via API.",
                    CAT_BACKEND,
                    McpCatalogEntry.KIND_REMOTE_HTTP_MCP,
                    "https://github.com/github/github-mcp-server",
                    "MIT",
                    "Remote Streamable HTTP endpoint (hosted by GitHub) — works directly on Android with zero local runtime",
                    McpProtocol.TRANSPORT_HTTP,
                    "https://api.githubcopilot.com/mcp/",
                    "",
                    "",
                    new String[0],
                    "GitHub Personal Access Token (Bearer header) or OAuth. Access to Copilot/Code Security tools depends on your GitHub account plan.",
                    "bearer",
                    new String[]{
                            "GitHub account with Personal Access Token (fine-grained recommended)",
                            "Internet connection (HTTPS)"
                    },
                    "Android (Remote Streamable HTTP), Desktop, Cloud",
                    "1. Install to add https://api.githubcopilot.com/mcp/.\n2. Create a fine-grained GitHub PAT with minimal repository scopes and paste it in Authentication (stored encrypted in Android Keystore).\n3. Tap Test & Connect to discover tools, then approve only the tools you want enabled.",
                    new String[]{
                            "Search repositories, code, issues & PRs",
                            "Read files & commit history",
                            "Inspect GitHub Actions workflow runs",
                            "Manage issues and pull requests (with approval)"
                    },
                    "Remote endpoint requires authentication and GitHub plan entitlements for certain features. Avoid granting broad write scopes unless needed.",
                    "0 KB (remote HTTP client built into Pocket IDE)",
                    "INTERNET (HTTPS to api.githubcopilot.com)",
                    false,
                    true
            ),
            new McpCatalogEntry(
                    "firebase-mcp",
                    "Firebase MCP Server",
                    "android",
                    "Official Firebase CLI MCP server for inspecting Firestore, Auth, Realtime Database, Crashlytics, Security Rules, and project configuration.",
                    CAT_ANDROID,
                    McpCatalogEntry.KIND_STDIO_MCP,
                    "https://github.com/firebase/firebase-tools",
                    "MIT",
                    "Integrated into Firebase CLI (Node.js + npx) over STDIO",
                    McpProtocol.TRANSPORT_STDIO,
                    "",
                    "",
                    "npx",
                    new String[]{"-y", "firebase-tools@latest", "mcp"},
                    "Firebase CLI login (`firebase login`) on the host machine running STDIO.",
                    "none",
                    new String[]{
                            "Node.js runtime (v18+)",
                            "npm / npx & Firebase CLI",
                            "Authenticated Firebase project on host"
                    },
                    "Desktop (macOS/Windows/Linux) or external bridge host. Android requires a user-managed HTTP/SSE bridge.",
                    "Run `npx -y firebase-tools@latest mcp` on a desktop/Termux host after signing into Firebase CLI, or expose it through an authenticated HTTP bridge URL.",
                    new String[]{
                            "Inspect Firestore documents & collections",
                            "Validate security rules",
                            "Query Auth & project config",
                            "Diagnose Firebase deployment status"
                    },
                    "Requires Node.js and Firebase CLI auth; cannot run natively inside standard Android without a user-managed host or bridge.",
                    "~80-140 MB (firebase-tools npm cache on host)",
                    "Local runtime execution + Firebase project access on host",
                    true,
                    true
            ),
            new McpCatalogEntry(
                    "postgres-mcp",
                    "PostgreSQL Reference MCP",
                    "database",
                    "Official MCP reference server for read-only PostgreSQL schema inspection and SQL querying over STDIO.",
                    CAT_DATABASE,
                    McpCatalogEntry.KIND_STDIO_MCP,
                    "https://github.com/modelcontextprotocol/servers",
                    "Apache-2.0 (legacy portions MIT)",
                    "Node.js / npx package (@modelcontextprotocol/server-postgres) over STDIO",
                    McpProtocol.TRANSPORT_STDIO,
                    "",
                    "",
                    "npx",
                    new String[]{"-y", "@modelcontextprotocol/server-postgres"},
                    "PostgreSQL connection URI passed as CLI argument on the host (never paste DB passwords into Room).",
                    "none",
                    new String[]{
                            "Node.js runtime (v18+)",
                            "npm / npx",
                            "Reachable PostgreSQL instance"
                    },
                    "Desktop or external Node.js host. On Android, use a remote HTTP bridge (or Supabase MCP).",
                    "Execute on a desktop host with your PostgreSQL URI or bridge via Streamable HTTP. Prefer read-only database roles.",
                    new String[]{
                            "List tables & column schemas",
                            "Execute read-only SQL queries",
                            "Explore relational foreign keys"
                    },
                    "Requires Node.js runtime and direct network access to Postgres. Not runnable natively on Android without an external host.",
                    "~30-60 MB (npm package cache on host)",
                    "Database network access on host",
                    true,
                    true
            ),
            new McpCatalogEntry(
                    "sqlite-mcp",
                    "SQLite Reference MCP",
                    "database",
                    "Official MCP reference server for inspecting SQLite schemas, running analytical queries, and managing local database tables.",
                    CAT_DATABASE,
                    McpCatalogEntry.KIND_STDIO_MCP,
                    "https://github.com/modelcontextprotocol/servers",
                    "Apache-2.0 (legacy portions MIT)",
                    "Reference MCP server executed over STDIO on a host environment",
                    McpProtocol.TRANSPORT_STDIO,
                    "",
                    "",
                    "npx",
                    new String[]{"-y", "@modelcontextprotocol/server-sqlite"},
                    "None (local SQLite file path on host).",
                    "none",
                    new String[]{
                            "Compatible Node.js or Python host runtime",
                            "Target .db / .sqlite file on host"
                    },
                    "Desktop or external bridge host. For quick on-device SQLite browsing inside Pocket IDE, use the built-in JSON & SQLite Viewer.",
                    "Run on a host machine with access to your SQLite file, or connect via a user-managed HTTP/SSE bridge.",
                    new String[]{
                            "Inspect table definitions & indexes",
                            "Execute SQL SELECT / write queries",
                            "Summarize business insights"
                    },
                    "STDIO server requires an external host runtime. On-device SQLite inspection in Pocket IDE is already built in without MCP.",
                    "~20-50 MB on host",
                    "Local file read/write on host",
                    true,
                    false
            )
    ));

    private McpMarketplaceCatalog() {}

    public static List<McpCatalogEntry> all() {
        return ENTRIES;
    }

    public static McpCatalogEntry findById(String id) {
        if (id == null) return null;
        for (McpCatalogEntry e : ENTRIES) {
            if (e.id.equals(id)) return e;
        }
        return null;
    }

    public static List<McpCatalogEntry> filter(String category, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        ArrayList<McpCatalogEntry> out = new ArrayList<McpCatalogEntry>();
        for (McpCatalogEntry e : ENTRIES) {
            boolean catOk = category == null || category.isEmpty() || CAT_ALL.equals(category)
                    || e.category.equalsIgnoreCase(category);
            if (!catOk) continue;
            if (!q.isEmpty()) {
                String hay = (e.name + " " + e.description + " " + e.category + " " + e.entryKindLabel()
                        + " " + e.licence + " " + e.transportType).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            out.add(e);
        }
        return out;
    }
}
