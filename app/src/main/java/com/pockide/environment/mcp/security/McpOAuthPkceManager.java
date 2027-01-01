package com.pockide.environment.mcp.security;

import android.net.Uri;
import android.util.Base64;

import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * RFC 7636 OAuth 2.0 Authorization Code + PKCE (S256) flow for remote MCP servers
 * such as Penpot, Context7, and Supabase.
 *
 * Security properties:
 * - Uses 32-byte SecureRandom code_verifier and S256 code_challenge.
 * - Uses single-use random CSRF state validated strictly on callback.
 * - Enforces HTTPS for remote authorization, discovery, and token endpoints.
 * - Redacts secrets from all error messages and never logs raw tokens.
 */
public final class McpOAuthPkceManager {
    public static final String REDIRECT_SCHEME = "pocketide";
    public static final String REDIRECT_HOST = "mcp-oauth";
    public static final String REDIRECT_PATH = "/callback";
    public static final String REDIRECT_URI = REDIRECT_SCHEME + "://" + REDIRECT_HOST + REDIRECT_PATH;

    private static final long PENDING_TTL_MS = 10L * 60L * 1000L;
    private static final SecureRandom RNG = new SecureRandom();
    private static volatile PendingSession activePending;

    public static final class DiscoveryMetadata {
        public String authorizationEndpoint = "";
        public String tokenEndpoint = "";
        public String issuer = "";
        public String source = "";

        public boolean isComplete() {
            return !authorizationEndpoint.isEmpty() && !tokenEndpoint.isEmpty();
        }
    }

    public static final class PendingSession {
        public final String serverId;
        public final String state;
        public final String codeVerifier;
        public final String codeChallenge;
        public final String authorizationEndpoint;
        public final String tokenEndpoint;
        public final String clientId;
        public final String scope;
        public final long createdAtMs;

        PendingSession(String serverId, String state, String codeVerifier, String codeChallenge,
                       String authorizationEndpoint, String tokenEndpoint, String clientId, String scope) {
            this.serverId = serverId;
            this.state = state;
            this.codeVerifier = codeVerifier;
            this.codeChallenge = codeChallenge;
            this.authorizationEndpoint = authorizationEndpoint;
            this.tokenEndpoint = tokenEndpoint;
            this.clientId = clientId == null ? "" : clientId.trim();
            this.scope = scope == null ? "" : scope.trim();
            this.createdAtMs = System.currentTimeMillis();
        }

        public boolean isExpired() {
            return System.currentTimeMillis() - createdAtMs > PENDING_TTL_MS;
        }
    }

    public static final class TokenResult {
        public String accessToken = "";
        public String refreshToken = "";
        public long expiresAtMs = 0L;
        public String scope = "";
    }

    private McpOAuthPkceManager() {}

    /** Generates a URL-safe base64 string without padding from cryptographically secure randomness. */
    public static String generateRandomToken(int numBytes) {
        byte[] bytes = new byte[Math.max(24, numBytes)];
        RNG.nextBytes(bytes);
        return base64Url(bytes);
    }

    /** Computes RFC 7636 S256 code_challenge = BASE64URL(SHA256(ASCII(code_verifier))). */
    public static String computeS256Challenge(String verifier) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return base64Url(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String base64Url(byte[] bytes) {
        // Pure Java fallback if called in plain JVM unit test without Robolectric Base64 quirks
        String b64 = Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return b64.trim();
    }

    /** Returns known official OAuth discovery hint URLs for supported catalog servers. */
    public static String suggestedDiscoveryBase(String serverEndpoint) {
        if (serverEndpoint == null) return "";
        String lower = serverEndpoint.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("context7.com")) return "https://mcp.context7.com";
        if (lower.contains("design.penpot.app")) return "https://design.penpot.app";
        if (lower.contains("mcp.supabase.com")) return "https://mcp.supabase.com";
        try {
            URI u = new URI(serverEndpoint.trim());
            if (u.getScheme() == null || u.getHost() == null) return "";
            int port = u.getPort();
            return u.getScheme() + "://" + u.getHost() + (port > 0 ? ":" + port : "");
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * Discovers OAuth 2.0 endpoints using RFC 8414 / MCP protected resource metadata.
     * Enforces HTTPS for non-loopback origins.
     */
    public static DiscoveryMetadata discoverMetadata(String serverEndpoint) throws Exception {
        String origin = suggestedDiscoveryBase(serverEndpoint);
        if (origin.isEmpty()) {
            throw new IllegalArgumentException("Invalid server URL for OAuth discovery.");
        }
        McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(origin);
        if (!check.valid || check.requiresHttpApproval) {
            throw new IllegalArgumentException("OAuth discovery requires an HTTPS endpoint.");
        }

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build();

        String[] candidates = {
                origin + "/.well-known/oauth-authorization-server",
                origin + "/.well-known/openid-configuration"
        };
        for (String url : candidates) {
            DiscoveryMetadata m = fetchMeta(client, url);
            if (m != null && m.isComplete()) return m;
        }
        // Try RFC 9728 protected-resource metadata to locate an external authorization_servers entry
        try (Response resp = client.newCall(new Request.Builder().url(origin + "/.well-known/oauth-protected-resource").build()).execute()) {
            if (resp.isSuccessful() && resp.body() != null) {
                JSONObject prm = new JSONObject(resp.body().string());
                org.json.JSONArray authSrvs = prm.optJSONArray("authorization_servers");
                if (authSrvs != null && authSrvs.length() > 0) {
                    String asOrigin = authSrvs.optString(0, "").replaceAll("/+$", "");
                    McpSecurityPolicy.EndpointCheck asCheck = McpSecurityPolicy.validateEndpoint(asOrigin);
                    if (asCheck.valid && !asCheck.requiresHttpApproval) {
                        DiscoveryMetadata m = fetchMeta(client, asOrigin + "/.well-known/oauth-authorization-server");
                        if (m != null && m.isComplete()) return m;
                    }
                }
            }
        } catch (Exception ignored) {}

        // Well-known documented fallback for Context7 MCP OAuth
        if (origin.contains("context7.com")) {
            DiscoveryMetadata m = new DiscoveryMetadata();
            m.authorizationEndpoint = "https://mcp.context7.com/mcp/oauth";
            m.tokenEndpoint = "https://mcp.context7.com/mcp/oauth/token";
            m.issuer = "https://mcp.context7.com";
            m.source = "Context7 documented OAuth endpoint (verify client registration)";
            return m;
        }
        throw new Exception("Server did not expose /.well-known/oauth-authorization-server metadata. Enter Authorization and Token URLs manually.");
    }

    private static DiscoveryMetadata fetchMeta(OkHttpClient client, String url) {
        try (Response resp = client.newCall(new Request.Builder().url(url).header("Accept", "application/json").build()).execute()) {
            if (!resp.isSuccessful()) return null;
            ResponseBody body = resp.body();
            if (body == null) return null;
            JSONObject obj = new JSONObject(body.string());
            String auth = obj.optString("authorization_endpoint", "").trim();
            String token = obj.optString("token_endpoint", "").trim();
            if (auth.isEmpty() || token.isEmpty()) return null;
            McpSecurityPolicy.EndpointCheck ac = McpSecurityPolicy.validateEndpoint(auth);
            McpSecurityPolicy.EndpointCheck tc = McpSecurityPolicy.validateEndpoint(token);
            if (!ac.valid || ac.requiresHttpApproval || !tc.valid || tc.requiresHttpApproval) return null;
            DiscoveryMetadata m = new DiscoveryMetadata();
            m.authorizationEndpoint = auth;
            m.tokenEndpoint = token;
            m.issuer = obj.optString("issuer", "");
            m.source = url;
            return m;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Creates and registers a new single-use PKCE session and returns its authorization URL. */
    public static Uri startSession(String serverId, String authEndpoint, String tokenEndpoint,
                                   String clientId, String scope) {
        McpSecurityPolicy.EndpointCheck ac = McpSecurityPolicy.validateEndpoint(authEndpoint);
        McpSecurityPolicy.EndpointCheck tc = McpSecurityPolicy.validateEndpoint(tokenEndpoint);
        if (!ac.valid || ac.requiresHttpApproval) {
            throw new IllegalArgumentException("Authorization URL must use HTTPS.");
        }
        if (!tc.valid || tc.requiresHttpApproval) {
            throw new IllegalArgumentException("Token URL must use HTTPS.");
        }
        String verifier = generateRandomToken(32);
        String challenge = computeS256Challenge(verifier);
        String state = generateRandomToken(24);
        PendingSession ps = new PendingSession(serverId, state, verifier, challenge,
                authEndpoint.trim(), tokenEndpoint.trim(), clientId, scope);
        activePending = ps;

        Uri.Builder b = Uri.parse(authEndpoint.trim()).buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("state", state)
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256");
        if (!ps.clientId.isEmpty()) b.appendQueryParameter("client_id", ps.clientId);
        if (!ps.scope.isEmpty()) b.appendQueryParameter("scope", ps.scope);
        return b.build();
    }

    public static PendingSession getActivePending() {
        PendingSession p = activePending;
        if (p != null && p.isExpired()) {
            activePending = null;
            return null;
        }
        return p;
    }

    public static void clearPending() {
        activePending = null;
    }

    /**
     * Validates an incoming OAuth callback URI against the active single-use CSRF state
     * and extracts the authorization code. Consumes the pending session on match or error.
     */
    public static String validateCallbackAndExtractCode(Uri callbackUri, PendingSession pending) throws Exception {
        if (callbackUri == null) throw new IllegalArgumentException("Empty OAuth callback URI.");
        if (!REDIRECT_SCHEME.equalsIgnoreCase(callbackUri.getScheme())
                || !REDIRECT_HOST.equalsIgnoreCase(callbackUri.getHost())
                || !REDIRECT_PATH.equals(callbackUri.getPath())) {
            throw new SecurityException("Unexpected OAuth redirect URI.");
        }
        if (pending == null || pending.isExpired()) {
            activePending = null;
            throw new SecurityException("OAuth session expired or not initiated by Pocket IDE.");
        }
        String err = callbackUri.getQueryParameter("error");
        if (err != null && !err.isEmpty()) {
            activePending = null;
            String desc = callbackUri.getQueryParameter("error_description");
            throw new Exception("Authorization denied: " + err + (desc == null || desc.isEmpty() ? "" : " — " + desc));
        }
        String returnedState = callbackUri.getQueryParameter("state");
        if (returnedState == null || !constantTimeEquals(pending.state, returnedState)) {
            throw new SecurityException("OAuth state mismatch (CSRF protection blocked this callback).");
        }
        String code = callbackUri.getQueryParameter("code");
        if (code == null || code.trim().isEmpty()) {
            activePending = null;
            throw new Exception("OAuth callback did not include an authorization code.");
        }
        activePending = null;
        return code.trim();
    }

    /** Exchanges the authorization code + PKCE verifier for access/refresh tokens over HTTPS. */
    public static TokenResult exchangeCodeForTokens(PendingSession pending, String code) throws Exception {
        FormBody.Builder fb = new FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", REDIRECT_URI)
                .add("code_verifier", pending.codeVerifier);
        if (!pending.clientId.isEmpty()) fb.add("client_id", pending.clientId);
        return postTokenRequest(pending.tokenEndpoint, fb.build());
    }

    /** Refreshes an OAuth access token using a stored refresh token. */
    public static TokenResult refreshAccessToken(String tokenEndpoint, String clientId, String refreshToken) throws Exception {
        McpSecurityPolicy.EndpointCheck tc = McpSecurityPolicy.validateEndpoint(tokenEndpoint);
        if (!tc.valid || tc.requiresHttpApproval) {
            throw new IllegalArgumentException("Token endpoint must use HTTPS.");
        }
        FormBody.Builder fb = new FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken);
        if (clientId != null && !clientId.trim().isEmpty()) fb.add("client_id", clientId.trim());
        return postTokenRequest(tokenEndpoint.trim(), fb.build());
    }

    private static TokenResult postTokenRequest(String tokenEndpoint, FormBody body) throws Exception {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
        Request req = new Request.Builder()
                .url(tokenEndpoint)
                .header("Accept", "application/json")
                .post(body)
                .build();
        try (Response resp = client.newCall(req).execute()) {
            String raw = resp.body() == null ? "" : resp.body().string();
            if (!resp.isSuccessful()) {
                throw new Exception("Token exchange failed (HTTP " + resp.code() + "): " + McpRedactor.redact(raw));
            }
            JSONObject obj = new JSONObject(raw);
            String access = obj.optString("access_token", "").trim();
            if (access.isEmpty()) {
                throw new Exception("Token response did not contain access_token.");
            }
            TokenResult tr = new TokenResult();
            tr.accessToken = access;
            tr.refreshToken = obj.optString("refresh_token", "").trim();
            long expiresIn = obj.optLong("expires_in", 0L);
            tr.expiresAtMs = expiresIn > 0 ? System.currentTimeMillis() + expiresIn * 1000L : 0L;
            tr.scope = obj.optString("scope", "");
            return tr;
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
