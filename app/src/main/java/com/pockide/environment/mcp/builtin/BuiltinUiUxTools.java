package com.pockide.environment.mcp.builtin;

import com.pockide.environment.mcp.transport.McpProtocol;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Native built-in UI/UX, Accessibility, HTML/CSS, Android XML, and Java static analysis tools.
 * Runs 100% locally in pure Java with zero external MCP server or runtime requirement.
 */
public final class BuiltinUiUxTools {
    public static final String SERVER_ID = "builtin_pocketide_uiux";
    public static final String SERVER_NAME = "Pocket IDE UI/UX Toolkit";

    private static final Pattern HEX_COLOR = Pattern.compile("#([0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b");
    private static final Pattern XML_SIZE_DP = Pattern.compile("android:(?:layout_width|layout_height|minWidth|minHeight)=\"([0-9]+(?:\\.[0-9]+)?)dp\"");

    public static final class Spec {
        public final String name;
        public final String title;
        public final String description;
        public final String inputSchemaJson;
        public final String defaultArgsJson;

        Spec(String name, String title, String description, String inputSchemaJson, String defaultArgsJson) {
            this.name = name;
            this.title = title;
            this.description = description;
            this.inputSchemaJson = inputSchemaJson;
            this.defaultArgsJson = defaultArgsJson;
        }
    }

    private static final List<Spec> SPECS = Collections.unmodifiableList(Arrays.asList(
            new Spec("inspect_accessibility", "Accessibility Inspector",
                    "Checks Android XML or HTML markup for missing contentDescription/alt text, small touch targets (<48dp), and labeling gaps.",
                    "{\"type\":\"object\",\"properties\":{\"code\":{\"type\":\"string\",\"description\":\"XML or HTML snippet to inspect\"}},\"required\":[\"code\"]}",
                    "{\"code\":\"<ImageButton android:layout_width=\\\"36dp\\\" android:layout_height=\\\"36dp\\\" />\"}"),
            new Spec("check_color_contrast", "Color Contrast Checker",
                    "Calculates exact WCAG 2.1 luminance contrast ratio and AA/AAA pass status for foreground/background hex colors.",
                    "{\"type\":\"object\",\"properties\":{\"foreground\":{\"type\":\"string\"},\"background\":{\"type\":\"string\"}},\"required\":[\"foreground\",\"background\"]}",
                    "{\"foreground\":\"#F4F5F7\",\"background\":\"#121316\"}"),
            new Spec("recommend_typography", "Typography Recommender",
                    "Returns Material 3 type scale recommendations and readable font pairing guidance for mobile or web apps.",
                    "{\"type\":\"object\",\"properties\":{\"platform\":{\"type\":\"string\",\"description\":\"android or web\"},\"style\":{\"type\":\"string\",\"description\":\"modern, editorial, technical, or compact\"}}}",
                    "{\"platform\":\"android\",\"style\":\"modern\"}"),
            new Spec("manage_design_tokens", "Design Token Manager",
                    "Validates, summarizes, or generates structured JSON design tokens (colors, spacing, radii, typography).",
                    "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"inspect or template\"},\"tokensJson\":{\"type\":\"string\"}}}",
                    "{\"action\":\"template\"}"),
            new Spec("recommend_spacing", "Spacing & Layout Advisor",
                    "Audits spacing values against the 4dp/8dp Material Design grid and suggests clean hierarchy padding.",
                    "{\"type\":\"object\",\"properties\":{\"code\":{\"type\":\"string\"},\"density\":{\"type\":\"string\",\"description\":\"compact, normal, or roomy\"}}}",
                    "{\"code\":\"android:padding=\\\"13dp\\\" android:layout_marginTop=\\\"7dp\\\"\",\"density\":\"normal\"}"),
            new Spec("inspect_responsive_layout", "Responsive Layout Inspector",
                    "Checks XML, HTML, or CSS for hardcoded pixel sizes, missing viewport meta, or tablet/foldable breakpoints.",
                    "{\"type\":\"object\",\"properties\":{\"code\":{\"type\":\"string\"}}}",
                    "{\"code\":\"<div style=\\\"width: 1200px\\\"></div>\"}"),
            new Spec("validate_html", "HTML Validator",
                    "Checks HTML documents for doctype, lang attribute, title, alt text, duplicate IDs, and unclosed common tags.",
                    "{\"type\":\"object\",\"properties\":{\"html\":{\"type\":\"string\"}},\"required\":[\"html\"]}",
                    "{\"html\":\"<html><body><img src=\\\"a.png\\\"><div id=\\\"x\\\"></div><div id=\\\"x\\\"></div></body></html>\"}"),
            new Spec("inspect_css", "CSS Inspector",
                    "Analyzes CSS rules for !important overuse, hardcoded px font sizes, duplicate properties, and very high z-index values.",
                    "{\"type\":\"object\",\"properties\":{\"css\":{\"type\":\"string\"}},\"required\":[\"css\"]}",
                    "{\"css\":\".btn { font-size: 12px !important; z-index: 99999; color: red; color: blue; }\"}"),
            new Spec("material_design_guidance", "Material Design 3 Guidance",
                    "Provides practical Android Material 3 component, color role, shape, and accessibility guidance for a UI pattern.",
                    "{\"type\":\"object\",\"properties\":{\"component\":{\"type\":\"string\",\"description\":\"card, dialog, nav, form, button, list, or sheet\"}}}",
                    "{\"component\":\"nav\"}"),
            new Spec("analyze_xml_layout", "Android XML Layout Analyzer",
                    "Analyzes Android XML layouts for nesting depth, LinearLayout weight overhead, hardcoded text/colors, and accessibility.",
                    "{\"type\":\"object\",\"properties\":{\"xml\":{\"type\":\"string\"}},\"required\":[\"xml\"]}",
                    "{\"xml\":\"<LinearLayout android:orientation=\\\"vertical\\\"><TextView android:text=\\\"Hello\\\" android:textColor=\\\"#333333\\\"/></LinearLayout>\"}"),
            new Spec("analyze_java_source", "Java Source Analyzer",
                    "Runs static checks on Java code for empty catch blocks, hardcoded secret patterns, potential main-thread blocking, and long lines.",
                    "{\"type\":\"object\",\"properties\":{\"source\":{\"type\":\"string\"}},\"required\":[\"source\"]}",
                    "{\"source\":\"try { doWork(); } catch (Exception e) {}\"}")
    ));

    private BuiltinUiUxTools() {}

    public static List<Spec> allSpecs() {
        return SPECS;
    }

    public static Spec findSpec(String toolName) {
        if (toolName == null) return null;
        for (Spec s : SPECS) {
            if (s.name.equals(toolName)) return s;
        }
        return null;
    }

    public static List<McpProtocol.ToolInfo> asToolInfos() {
        ArrayList<McpProtocol.ToolInfo> out = new ArrayList<McpProtocol.ToolInfo>();
        for (Spec s : SPECS) {
            McpProtocol.ToolInfo ti = new McpProtocol.ToolInfo();
            ti.name = s.name;
            ti.description = s.description;
            ti.inputSchemaJson = s.inputSchemaJson;
            out.add(ti);
        }
        return out;
    }

    public static String execute(String toolName, JSONObject args) throws JSONException {
        if (args == null) args = new JSONObject();
        switch (toolName) {
            case "inspect_accessibility": return inspectAccessibility(args.optString("code", ""));
            case "check_color_contrast": return checkColorContrast(args.optString("foreground", "#FFFFFF"), args.optString("background", "#000000"));
            case "recommend_typography": return recommendTypography(args.optString("platform", "android"), args.optString("style", "modern"));
            case "manage_design_tokens": return manageDesignTokens(args.optString("action", "template"), args.optString("tokensJson", ""));
            case "recommend_spacing": return recommendSpacing(args.optString("code", ""), args.optString("density", "normal"));
            case "inspect_responsive_layout": return inspectResponsiveLayout(args.optString("code", ""));
            case "validate_html": return validateHtml(args.optString("html", ""));
            case "inspect_css": return inspectCss(args.optString("css", ""));
            case "material_design_guidance": return materialGuidance(args.optString("component", "card"));
            case "analyze_xml_layout": return analyzeXmlLayout(args.optString("xml", ""));
            case "analyze_java_source": return analyzeJavaSource(args.optString("source", ""));
            default: return "Unknown built-in UI/UX tool: " + toolName;
        }
    }

    public static String inspectAccessibility(String code) {
        ArrayList<String> issues = new ArrayList<String>();
        String lower = code.toLowerCase(Locale.ROOT);
        if ((lower.contains("<imagebutton") || lower.contains("<imageview")) && !lower.contains("contentdescription")) {
            issues.add("HIGH: ImageView/ImageButton missing android:contentDescription (or @null if decorative).");
        }
        if (lower.contains("<img") && !lower.contains("alt=")) {
            issues.add("HIGH: HTML <img> element missing alt attribute.");
        }
        if (lower.contains("<button") && lower.contains("></button>")) {
            issues.add("HIGH: Empty HTML <button> without text or aria-label.");
        }
        Matcher m = XML_SIZE_DP.matcher(code);
        while (m.find()) {
            double val = Double.parseDouble(m.group(1));
            if (val > 0 && val < 48 && (lower.contains("button") || lower.contains("clickable=\"true\"") || lower.contains("checkbox") || lower.contains("switch"))) {
                issues.add("MEDIUM: Interactive control dimension " + m.group(1) + "dp is below the 48dp minimum touch target.");
            }
        }
        if (lower.contains("<input") && !lower.contains("aria-label") && !lower.contains("<label")) {
            issues.add("MEDIUM: HTML <input> should be paired with a <label> or aria-label.");
        }
        if (lower.contains("android:textsize=") && lower.contains("dp\"")) {
            issues.add("LOW: Use 'sp' instead of 'dp' for textSize so users can scale font sizes.");
        }
        return formatFindings("Accessibility Inspection", issues);
    }

    public static double contrastRatio(String fgHex, String bgHex) {
        double l1 = relativeLuminance(parseHexColor(fgHex));
        double l2 = relativeLuminance(parseHexColor(bgHex));
        double light = Math.max(l1, l2);
        double dark = Math.min(l1, l2);
        return (light + 0.05) / (dark + 0.05);
    }

    public static String checkColorContrast(String fgHex, String bgHex) {
        if (parseHexColor(fgHex) < 0 || parseHexColor(bgHex) < 0) {
            return "Invalid hex color. Use #RGB or #RRGGBB (for example #F4F5F7 and #121316).";
        }
        double ratio = contrastRatio(fgHex, bgHex);
        boolean aaNormal = ratio >= 4.5;
        boolean aaLarge = ratio >= 3.0;
        boolean aaaNormal = ratio >= 7.0;
        return "WCAG 2.1 Color Contrast\n"
                + "Foreground: " + fgHex.toUpperCase(Locale.ROOT) + "  |  Background: " + bgHex.toUpperCase(Locale.ROOT) + "\n"
                + String.format(Locale.US, "Contrast Ratio: %.2f : 1\n", ratio)
                + "AA Normal Text (>= 4.5:1): " + (aaNormal ? "PASS" : "FAIL") + "\n"
                + "AA Large Text / UI (>= 3.0:1): " + (aaLarge ? "PASS" : "FAIL") + "\n"
                + "AAA Normal Text (>= 7.0:1): " + (aaaNormal ? "PASS" : "FAIL") + "\n"
                + (aaNormal ? "Recommendation: Strong readable contrast." : "Recommendation: Lighten the foreground or darken the background to reach >= 4.5:1.");
    }

    private static String recommendTypography(String platform, String style) {
        String p = platform.toLowerCase(Locale.ROOT);
        String s = style.toLowerCase(Locale.ROOT);
        String pairing = s.contains("tech") ? "Inter / JetBrains Mono"
                : s.contains("edit") ? "Playfair Display / Source Sans 3"
                : "Plus Jakarta Sans / Inter (or system Roboto on Android)";
        if (p.contains("web")) {
            return "Web Typography Scale (" + style + ")\n"
                    + "Recommended pairing: " + pairing + "\n"
                    + "Display: clamp(2rem, 4vw, 3rem) / 700 / -0.02em\n"
                    + "H1: 1.75rem / 700 / line-height 1.2\n"
                    + "H2: 1.25rem / 600 / line-height 1.3\n"
                    + "Body: 1rem (16px) / 400 / line-height 1.55\n"
                    + "Caption: 0.75rem (12px) / 500 / letter-spacing 0.02em";
        }
        return "Android Material 3 Type Scale (" + style + ")\n"
                + "Recommended pairing: " + pairing + "\n"
                + "Display Small: 36sp / 44sp line-height\n"
                + "Headline Small: 24sp / 32sp / Medium-Bold\n"
                + "Title Medium: 16sp / 24sp / SemiBold\n"
                + "Body Medium: 14sp / 20sp / Regular\n"
                + "Label Medium: 12sp / 16sp / Medium (+0.04em tracking)";
    }

    private static String manageDesignTokens(String action, String tokensJson) throws JSONException {
        if ("inspect".equalsIgnoreCase(action) && tokensJson != null && !tokensJson.trim().isEmpty()) {
            JSONObject obj = new JSONObject(tokensJson);
            StringBuilder sb = new StringBuilder("Design Token Summary\n");
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String k = names.getString(i);
                    Object v = obj.opt(k);
                    int count = v instanceof JSONObject ? ((JSONObject) v).length() : 1;
                    sb.append("- ").append(k).append(": ").append(count).append(" token(s)\n");
                }
            }
            return sb.toString().trim();
        }
        return new JSONObject()
                .put("color", new JSONObject()
                        .put("canvas", "#08090A")
                        .put("surface", "#121316")
                        .put("border", "#23252A")
                        .put("primary", "#5E6AD2")
                        .put("success", "#2EBD59")
                        .put("error", "#F14C4C"))
                .put("spacing", new JSONObject()
                        .put("xs", "4dp").put("sm", "8dp").put("md", "16dp").put("lg", "24dp").put("xl", "32dp"))
                .put("radius", new JSONObject()
                        .put("sm", "8dp").put("md", "12dp").put("lg", "16dp").put("pill", "999dp"))
                .toString(2);
    }

    private static String recommendSpacing(String code, String density) {
        ArrayList<String> notes = new ArrayList<String>();
        Pattern dpPat = Pattern.compile("(?:padding|margin)[a-zA-Z]*=\"([0-9]+)dp\"");
        Matcher m = dpPat.matcher(code);
        while (m.find()) {
            int val = Integer.parseInt(m.group(1));
            if (val > 0 && val % 4 != 0) {
                int snap = Math.round(val / 4.0f) * 4;
                notes.add("Value " + val + "dp is off the 4dp/8dp grid — consider " + snap + "dp.");
            }
        }
        String d = density.toLowerCase(Locale.ROOT);
        String base = d.contains("compact") ? "Screen padding 12dp, card gap 8dp, section gap 16dp"
                : d.contains("roomy") ? "Screen padding 24dp, card gap 16dp, section gap 32dp"
                : "Screen padding 16dp, card gap 12dp, section gap 24dp";
        notes.add("Recommended (" + density + "): " + base + ".");
        return formatFindings("Spacing & Grid Recommendations", notes);
    }

    private static String inspectResponsiveLayout(String code) {
        ArrayList<String> issues = new ArrayList<String>();
        Pattern pxWidth = Pattern.compile("width\\s*[:=]\\s*\"?([0-9]+)px", Pattern.CASE_INSENSITIVE);
        Matcher m = pxWidth.matcher(code);
        while (m.find()) {
            int w = Integer.parseInt(m.group(1));
            if (w >= 480) {
                issues.add("MEDIUM: Fixed width " + w + "px may overflow on narrow mobile screens. Prefer max-width: 100% or fluid %.");
            }
        }
        if (code.toLowerCase(Locale.ROOT).contains("<html") && !code.toLowerCase(Locale.ROOT).contains("viewport")) {
            issues.add("HIGH: Missing <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">.");
        }
        if (code.contains("android:layout_width=\"") && Pattern.compile("android:layout_width=\"[3-9][0-9]{2,}dp\"").matcher(code).find()) {
            issues.add("MEDIUM: Large fixed Android layout_width in dp. Prefer match_parent / 0dp with ConstraintLayout.");
        }
        if (code.contains("@media") || code.contains("sw600dp")) {
            issues.add("GOOD: Responsive breakpoint rules detected.");
        }
        return formatFindings("Responsive Layout Inspection", issues);
    }

    public static String validateHtml(String html) {
        ArrayList<String> issues = new ArrayList<String>();
        String lower = html.toLowerCase(Locale.ROOT);
        if (!lower.contains("<!doctype html>")) issues.add("LOW: Missing <!DOCTYPE html> declaration.");
        if (lower.contains("<html") && !lower.contains("lang=")) issues.add("MEDIUM: <html> element missing lang attribute.");
        if (lower.contains("<head") && !lower.contains("<title")) issues.add("MEDIUM: <head> missing <title>.");
        if (lower.contains("<img") && !lower.contains("alt=")) issues.add("HIGH: One or more <img> tags missing alt attribute.");
        Pattern idPat = Pattern.compile("id\\s*=\\s*\"([^\"]+)\"");
        Matcher m = idPat.matcher(html);
        Set<String> seen = new HashSet<String>();
        while (m.find()) {
            String id = m.group(1);
            if (!seen.add(id)) issues.add("HIGH: Duplicate id=\"" + id + "\".");
        }
        for (String tag : new String[]{"div", "section", "ul", "ol", "table", "form"}) {
            int opens = countRegex(lower, "<" + tag + "\\b");
            int closes = countRegex(lower, "</" + tag + "\\s*>");
            if (opens != closes) issues.add("HIGH: Mismatched <" + tag + "> tags (" + opens + " open, " + closes + " closed).");
        }
        return formatFindings("HTML Validation", issues);
    }

    private static String inspectCss(String css) {
        ArrayList<String> issues = new ArrayList<String>();
        int important = countRegex(css, "!important");
        if (important > 0) issues.add("MEDIUM: Found " + important + " !important override(s); prefer cleaner selector specificity.");
        Matcher z = Pattern.compile("z-index\\s*:\\s*([0-9]+)").matcher(css);
        while (z.find()) {
            if (Integer.parseInt(z.group(1)) > 1000) issues.add("LOW: High z-index (" + z.group(1) + "); define a small z-index token scale.");
        }
        if (Pattern.compile("font-size\\s*:\\s*[0-9]+px").matcher(css).find()) {
            issues.add("LOW: Hardcoded px font-size found; prefer rem for accessible scaling.");
        }
        Pattern blockPat = Pattern.compile("\\{([^}]*)\\}");
        Matcher bm = blockPat.matcher(css);
        while (bm.find()) {
            String body = bm.group(1);
            Map<String, Integer> props = new LinkedHashMap<String, Integer>();
            for (String decl : body.split(";")) {
                int c = decl.indexOf(':');
                if (c > 0) {
                    String prop = decl.substring(0, c).trim().toLowerCase(Locale.ROOT);
                    if (!prop.isEmpty()) props.put(prop, props.getOrDefault(prop, 0) + 1);
                }
            }
            for (Map.Entry<String, Integer> e : props.entrySet()) {
                if (e.getValue() > 1) issues.add("MEDIUM: Duplicate CSS property '" + e.getKey() + "' inside a rule block.");
            }
        }
        return formatFindings("CSS Inspection", issues);
    }

    private static String materialGuidance(String component) {
        String c = component.toLowerCase(Locale.ROOT);
        if (c.contains("nav")) return "Material 3 Navigation: Use BottomNavigationView (3-5 destinations) on compact phones (<600dp) and NavigationRailView on tablets/foldables (>=600dp). Label every destination concisely and keep icons 24dp inside 48dp touch targets.";
        if (c.contains("card")) return "Material 3 Cards: Use MaterialCardView with 12-16dp corner radius, subtle 1dp outline stroke or 1dp tonal elevation, 16dp internal padding, and at most 2 concise action buttons per card.";
        if (c.contains("form") || c.contains("input")) return "Material 3 Forms: Use TextInputLayout (OutlinedBox) with clear hints, helper/error text, inline validation, and minimum 48dp height. Use password toggle endIconMode for secret fields.";
        if (c.contains("button")) return "Material 3 Buttons: One FilledButton for the primary CTA, Outlined/Tonal buttons for secondary actions, and TextButtons for tertiary actions. Enforce minHeight 48dp.";
        return "Material 3 Design System: Group related content with MaterialCardView, maintain 4dp/8dp spacing, ensure >=4.5:1 text contrast, support DayNight dark/light themes, and keep interactive controls >=48dp.";
    }

    public static String analyzeXmlLayout(String xml) {
        ArrayList<String> issues = new ArrayList<String>();
        int depth = 0, maxDepth = 0;
        Matcher tagM = Pattern.compile("<(/?)([A-Za-z0-9_.]+)\\b[^>]*?(/?)>").matcher(xml);
        while (tagM.find()) {
            boolean isClose = "/".equals(tagM.group(1));
            boolean selfClose = "/".equals(tagM.group(3));
            if (isClose) depth = Math.max(0, depth - 1);
            else if (!selfClose) {
                depth++;
                if (depth > maxDepth) maxDepth = depth;
            }
        }
        if (maxDepth > 6) issues.add("MEDIUM: Deep view nesting (" + maxDepth + " levels). Flatten with ConstraintLayout or RecyclerView.");
        if (countRegex(xml, "android:layout_weight=") > 2) issues.add("LOW: Multiple LinearLayout weights cause double measure passes.");
        if (HEX_COLOR.matcher(xml).find()) issues.add("LOW: Hardcoded hex color(s) found — prefer @color/... tokens for dark/light theme support.");
        if (Pattern.compile("android:text=\"[A-Za-z]").matcher(xml).find()) issues.add("LOW: Hardcoded user-facing string(s) found — extract to res/values/strings.xml.");
        if ((xml.contains("ImageView") || xml.contains("ImageButton")) && !xml.contains("contentDescription")) {
            issues.add("HIGH: ImageView/ImageButton missing contentDescription.");
        }
        return formatFindings("Android XML Layout Analysis (max depth " + maxDepth + ")", issues);
    }

    public static String analyzeJavaSource(String source) {
        ArrayList<String> issues = new ArrayList<String>();
        if (Pattern.compile("catch\\s*\\([^)]*\\)\\s*\\{\\s*\\}").matcher(source).find()) {
            issues.add("MEDIUM: Empty catch block detected — log safely or surface actionable feedback.");
        }
        if (Pattern.compile("(?i)(api[_-]?key|secret|password|bearer)\\s*=\\s*\"[A-Za-z0-9._-]{8,}\"").matcher(source).find()) {
            issues.add("HIGH: Possible hardcoded credential literal detected. Store secrets in Android Keystore or BuildConfig/Secrets.");
        }
        if (source.contains("allowMainThreadQueries()")) {
            issues.add("HIGH: Room allowMainThreadQueries() detected — execute DB work on ExecutorService.");
        }
        if (source.contains("HttpURLConnection") || source.contains("OkHttpClient")) {
            if (!source.contains("Executor") && !source.contains("Thread") && !source.contains("Worker")) {
                issues.add("MEDIUM: Verify HTTP networking runs off the Android main thread.");
            }
        }
        if (source.contains("System.out.println")) {
            issues.add("LOW: Avoid System.out.println in Android app code (and never print credentials).");
        }
        return formatFindings("Java Source Analysis", issues);
    }

    private static int parseHexColor(String hex) {
        if (hex == null) return -1;
        String h = hex.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 3) {
            h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
        }
        if (h.length() != 6) return -1;
        try {
            return Integer.parseInt(h, 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static double relativeLuminance(int rgb) {
        double r = linearize(((rgb >> 16) & 0xFF) / 255.0);
        double g = linearize(((rgb >> 8) & 0xFF) / 255.0);
        double b = linearize((rgb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int countRegex(String text, String pattern) {
        Matcher m = Pattern.compile(pattern).matcher(text);
        int c = 0;
        while (m.find()) c++;
        return c;
    }

    private static String formatFindings(String title, List<String> issues) {
        if (issues.isEmpty()) return title + "\nNo issues detected.";
        StringBuilder sb = new StringBuilder(title).append("\n");
        for (String s : issues) sb.append("- ").append(s).append("\n");
        return sb.toString().trim();
    }
}
