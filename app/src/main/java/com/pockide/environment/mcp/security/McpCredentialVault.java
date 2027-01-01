package com.pockide.environment.mcp.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Android Keystore-backed AES-256-GCM credential vault for MCP authentication secrets.
 * Secrets are never persisted in Room or written in plaintext preferences on Android.
 */
public class McpCredentialVault {
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "pocketide_mcp_aes_key_v1";
    private static final String PREF_NAME = "pockide_mcp_vault_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;

    /** Pluggable encryption strategy so JVM/Robolectric unit tests can inject a software AES key. */
    public interface CryptoEngine {
        byte[] encrypt(byte[] plaintext) throws Exception;
        byte[] decrypt(byte[] ivAndCiphertext) throws Exception;
    }

    private static volatile CryptoEngine testEngine;

    private final SharedPreferences prefs;
    private final CryptoEngine engine;

    public McpCredentialVault(Context context) {
        this(context, testEngine != null ? testEngine : new AndroidKeystoreEngine());
    }

    public McpCredentialVault(Context context, CryptoEngine engine) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        this.engine = engine;
    }

    public static void overrideCryptoForTesting(CryptoEngine engine) {
        testEngine = engine;
    }

    public static final class StoredSecret {
        public String token = "";
        public String headerName = "";
        public String oauthRefreshToken = "";
        public long expiresAtMs = 0L;
        public final LinkedHashMap<String, String> extraHeaders = new LinkedHashMap<String, String>();

        public boolean isEmpty() {
            return (token == null || token.trim().isEmpty())
                    && (oauthRefreshToken == null || oauthRefreshToken.trim().isEmpty())
                    && extraHeaders.isEmpty();
        }
    }

    public String saveSecret(String authRefId, StoredSecret secret) throws Exception {
        if (authRefId == null || authRefId.trim().isEmpty()) {
            throw new IllegalArgumentException("authRefId is required");
        }
        if (secret == null || secret.isEmpty()) {
            deleteSecret(authRefId);
            return "";
        }
        JSONObject json = new JSONObject();
        json.put("token", secret.token == null ? "" : secret.token);
        json.put("headerName", secret.headerName == null ? "" : secret.headerName);
        json.put("oauthRefreshToken", secret.oauthRefreshToken == null ? "" : secret.oauthRefreshToken);
        json.put("expiresAtMs", secret.expiresAtMs);
        JSONObject hdrs = new JSONObject();
        for (Map.Entry<String, String> e : secret.extraHeaders.entrySet()) {
            if (e.getKey() != null && !e.getKey().trim().isEmpty() && e.getValue() != null) {
                hdrs.put(e.getKey().trim(), e.getValue());
            }
        }
        json.put("extraHeaders", hdrs);

        byte[] encrypted = engine.encrypt(json.toString().getBytes(StandardCharsets.UTF_8));
        String encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP);
        prefs.edit().putString(authRefId, encoded).apply();
        return authRefId;
    }

    public StoredSecret loadSecret(String authRefId) {
        StoredSecret out = new StoredSecret();
        if (authRefId == null || authRefId.trim().isEmpty()) return out;
        String encoded = prefs.getString(authRefId, null);
        if (encoded == null || encoded.isEmpty()) return out;
        try {
            byte[] blob = Base64.decode(encoded, Base64.NO_WRAP);
            byte[] plain = engine.decrypt(blob);
            JSONObject json = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            out.token = json.optString("token", "");
            out.headerName = json.optString("headerName", "");
            out.oauthRefreshToken = json.optString("oauthRefreshToken", "");
            out.expiresAtMs = json.optLong("expiresAtMs", 0L);
            JSONObject hdrs = json.optJSONObject("extraHeaders");
            if (hdrs != null) {
                Iterator<String> it = hdrs.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    out.extraHeaders.put(k, hdrs.optString(k, ""));
                }
            }
        } catch (Exception ignored) {
            // Fail closed: return empty secret without logging sensitive material
            return new StoredSecret();
        }
        return out;
    }

    public boolean hasSecret(String authRefId) {
        return authRefId != null && !authRefId.isEmpty() && prefs.contains(authRefId);
    }

    public void deleteSecret(String authRefId) {
        if (authRefId == null || authRefId.isEmpty()) return;
        prefs.edit().remove(authRefId).apply();
    }

    public void wipeAll() {
        prefs.edit().clear().apply();
    }

    public static String newRefId(String serverId) {
        return "cred_" + (serverId == null ? "srv" : serverId.replaceAll("[^a-zA-Z0-9_]", "_"));
    }

    private static final class AndroidKeystoreEngine implements CryptoEngine {
        private SecretKey getOrCreateKey() throws Exception {
            KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
                if (entry instanceof KeyStore.SecretKeyEntry) {
                    return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
                }
            }
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build();
            kg.init(spec);
            return kg.generateKey();
        }

        @Override
        public byte[] encrypt(byte[] plaintext) throws Exception {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plaintext);
            byte[] combined = new byte[1 + iv.length + ct.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(ct, 0, combined, 1 + iv.length, ct.length);
            return combined;
        }

        @Override
        public byte[] decrypt(byte[] ivAndCiphertext) throws Exception {
            if (ivAndCiphertext == null || ivAndCiphertext.length < 2 + IV_BYTES) {
                throw new IllegalArgumentException("Corrupted credential payload");
            }
            int ivLen = ivAndCiphertext[0] & 0xFF;
            if (ivLen < 8 || ivLen > 32 || 1 + ivLen >= ivAndCiphertext.length) {
                throw new IllegalArgumentException("Invalid IV length");
            }
            byte[] iv = new byte[ivLen];
            System.arraycopy(ivAndCiphertext, 1, iv, 0, ivLen);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(ivAndCiphertext, 1 + ivLen, ivAndCiphertext.length - 1 - ivLen);
        }
    }

    /** Convenience AES-256-GCM software engine for unit tests only (never used on device). */
    public static CryptoEngine createInMemoryAesEngineForTesting() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(256, new SecureRandom());
        final SecretKey key = kg.generateKey();
        return new CryptoEngine() {
            @Override
            public byte[] encrypt(byte[] plaintext) throws Exception {
                byte[] iv = new byte[IV_BYTES];
                new SecureRandom().nextBytes(iv);
                Cipher cipher = Cipher.getInstance(TRANSFORMATION);
                cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                byte[] ct = cipher.doFinal(plaintext);
                byte[] out = new byte[1 + iv.length + ct.length];
                out[0] = (byte) iv.length;
                System.arraycopy(iv, 0, out, 1, iv.length);
                System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
                return out;
            }

            @Override
            public byte[] decrypt(byte[] ivAndCiphertext) throws Exception {
                int ivLen = ivAndCiphertext[0] & 0xFF;
                byte[] iv = new byte[ivLen];
                System.arraycopy(ivAndCiphertext, 1, iv, 0, ivLen);
                Cipher cipher = Cipher.getInstance(TRANSFORMATION);
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                return cipher.doFinal(ivAndCiphertext, 1 + ivLen, ivAndCiphertext.length - 1 - ivLen);
            }
        };
    }
}
