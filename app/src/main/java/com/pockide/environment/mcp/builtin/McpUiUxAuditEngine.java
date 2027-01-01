package com.pockide.environment.mcp.builtin;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One-tap offline UI/UX audit engine powered by Pocket IDE's built-in MCP tools.
 * Scans either a single active file or an entire project directory (XML, HTML, CSS, Java)
 * and produces a 0-100 score, prioritized findings, and a copyable AI-ready report.
 */
public final class McpUiUxAuditEngine {
    public static final class Finding {
        public final String fileLabel;
        public final String toolName;
        public final String severity; // "issue", "warn", "pass"
        public final String detail;

        Finding(String fileLabel, String toolName, String severity, String detail) {
            this.fileLabel = fileLabel;
            this.toolName = toolName;
            this.severity = severity;
            this.detail = detail;
        }
    }

    public static final class AuditReport {
        public final String targetLabel;
        public final int filesScanned;
        public final int issueCount;
        public final int warnCount;
        public final int passCount;
        public final int score;
        public final List<Finding> findings;

        AuditReport(String targetLabel, int filesScanned, int issueCount, int warnCount, int passCount,
                    int score, List<Finding> findings) {
            this.targetLabel = targetLabel;
            this.filesScanned = filesScanned;
            this.issueCount = issueCount;
            this.warnCount = warnCount;
            this.passCount = passCount;
            this.score = score;
            this.findings = Collections.unmodifiableList(findings);
        }

        public String toMarkdown() {
            StringBuilder sb = new StringBuilder();
            sb.append("Pocket IDE UI/UX Audit — ").append(targetLabel).append("\n");
            sb.append("Score: ").append(score).append("/100 · ")
                    .append(filesScanned).append(" file(s) · ")
                    .append(issueCount).append(" issue(s) · ")
                    .append(warnCount).append(" warning(s) · ")
                    .append(passCount).append(" passed\n\n");
            for (Finding f : findings) {
                String tag = "issue".equals(f.severity) ? "[ISSUE]" : "warn".equals(f.severity) ? "[WARN]" : "[PASS]";
                sb.append(tag).append(" ").append(f.fileLabel).append(" (").append(f.toolName).append(")\n");
                sb.append(f.detail.trim()).append("\n\n");
            }
            return sb.toString().trim();
        }
    }

    private static String pendingAiPrompt;

    private McpUiUxAuditEngine() {}

    public static synchronized void setPendingAiPrompt(String prompt) {
        pendingAiPrompt = (prompt == null || prompt.trim().isEmpty()) ? null : prompt.trim();
    }

    public static synchronized String consumePendingAiPrompt() {
        String out = pendingAiPrompt;
        pendingAiPrompt = null;
        return out;
    }

    public static String formatAiPrompt(AuditReport report) {
        if (report == null) return "";
        return "Fix the UI/UX Audit findings below using accessible Material Design 3 XML and 48dp minimum touch targets where applicable:\n\n"
                + report.toMarkdown();
    }

    public static AuditReport auditSingle(String fileName, String content) {
        ArrayList<Finding> findings = new ArrayList<Finding>();
        int[] counts = new int[3]; // issues, warns, passes
        scanText(fileName == null ? "Active file" : fileName, content == null ? "" : content, findings, counts);
        return buildReport(fileName == null ? "Active file" : fileName, 1, findings, counts);
    }

    public static AuditReport auditProject(File projectDir) {
        ArrayList<Finding> findings = new ArrayList<Finding>();
        int[] counts = new int[3];
        if (projectDir == null || !projectDir.isDirectory()) {
            return buildReport("No project", 0, findings, counts);
        }
        ArrayList<File> files = new ArrayList<File>();
        collectAuditableFiles(projectDir, files, 0);
        int maxFiles = Math.min(files.size(), 30);
        for (int i = 0; i < maxFiles; i++) {
            File f = files.get(i);
            String rel = f.getAbsolutePath().startsWith(projectDir.getAbsolutePath())
                    ? f.getAbsolutePath().substring(projectDir.getAbsolutePath().length() + 1)
                    : f.getName();
            String text = readSmall(f, 96 * 1024);
            if (!text.isEmpty()) {
                scanText(rel, text, findings, counts);
            }
        }
        return buildReport(projectDir.getName(), maxFiles, findings, counts);
    }

    private static AuditReport buildReport(String label, int files, List<Finding> findings, int[] counts) {
        if (findings.isEmpty()) {
            findings.add(new Finding(label, "material_design_guidance", "pass",
                    "No XML, HTML, CSS, or Java UI issues detected. Keep touch targets >= 48dp and contrast >= 4.5:1."));
            counts[2]++;
        }
        int score = Math.max(10, Math.min(100, 100 - counts[0] * 12 - counts[1] * 4));
        return new AuditReport(label, files, counts[0], counts[1], counts[2], score, findings);
    }

    private static void scanText(String fileLabel, String content, List<Finding> findings, int[] counts) {
        String lower = fileLabel.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xml")) {
            recordTool(fileLabel, "inspect_accessibility", safeExec("inspect_accessibility", "code", content), findings, counts);
            recordTool(fileLabel, "analyze_xml_layout", safeExec("analyze_xml_layout", "xml", content), findings, counts);
            recordTool(fileLabel, "recommend_spacing", safeExec("recommend_spacing", "code", content), findings, counts);
        } else if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            recordTool(fileLabel, "validate_html", safeExec("validate_html", "html", content), findings, counts);
            recordTool(fileLabel, "inspect_accessibility", safeExec("inspect_accessibility", "code", content), findings, counts);
            recordTool(fileLabel, "inspect_responsive_layout", safeExec("inspect_responsive_layout", "code", content), findings, counts);
        } else if (lower.endsWith(".css")) {
            recordTool(fileLabel, "inspect_css", safeExec("inspect_css", "css", content), findings, counts);
            recordTool(fileLabel, "inspect_responsive_layout", safeExec("inspect_responsive_layout", "code", content), findings, counts);
        } else if (lower.endsWith(".java")) {
            recordTool(fileLabel, "analyze_java_source", safeExec("analyze_java_source", "source", content), findings, counts);
        }
    }

    private static String safeExec(String toolName, String key, String value) {
        try {
            return BuiltinUiUxTools.execute(toolName, json(key, value));
        } catch (Exception e) {
            return "";
        }
    }

    private static void recordTool(String fileLabel, String toolName, String rawOut,
                                   List<Finding> findings, int[] counts) {
        if (rawOut == null || rawOut.trim().isEmpty()) return;
        String lower = rawOut.toLowerCase(Locale.ROOT);
        boolean isPass = lower.contains("no issues") || lower.contains("no obvious")
                || lower.contains("looks clean") || lower.contains("all checks passed")
                || lower.contains("0 issue") || lower.contains("well-aligned");
        boolean isIssue = lower.contains("missing contentdescription") || lower.contains("duplicate id")
                || lower.contains("empty catch") || lower.contains("hardcoded secret")
                || lower.contains("small touch target") || lower.contains("<48dp")
                || lower.contains("missing alt");
        if (isPass && !isIssue) {
            counts[2]++;
            findings.add(new Finding(fileLabel, toolName, "pass", shorten(rawOut)));
        } else if (isIssue) {
            counts[0]++;
            findings.add(new Finding(fileLabel, toolName, "issue", shorten(rawOut)));
        } else {
            counts[1]++;
            findings.add(new Finding(fileLabel, toolName, "warn", shorten(rawOut)));
        }
    }

    private static String shorten(String s) {
        String t = s.trim();
        return t.length() > 600 ? t.substring(0, 600) + "\n…" : t;
    }

    private static JSONObject json(String key, String value) {
        JSONObject o = new JSONObject();
        try { o.put(key, value); } catch (Exception ignored) {}
        return o;
    }

    private static void collectAuditableFiles(File dir, List<File> out, int depth) {
        if (depth > 6 || out.size() >= 30) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            String n = f.getName();
            if (n.equals("build") || n.equals("bin") || n.equals("gen") || n.startsWith(".")) continue;
            if (f.isDirectory()) {
                collectAuditableFiles(f, out, depth + 1);
            } else {
                String lower = n.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".xml") || lower.endsWith(".html") || lower.endsWith(".css") || lower.endsWith(".java")) {
                    // Prioritize layout/drawable XMLs and web files
                    if (lower.endsWith(".xml") && !f.getAbsolutePath().contains("layout") && !f.getAbsolutePath().contains("drawable") && depth > 1) {
                        continue;
                    }
                    out.add(f);
                    if (out.size() >= 30) return;
                }
            }
        }
    }

    private static String readSmall(File f, int maxBytes) {
        try (FileInputStream in = new FileInputStream(f)) {
            int len = (int) Math.min(f.length(), maxBytes);
            byte[] buf = new byte[len];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Exception ignored) {
            return "";
        }
    }
}
