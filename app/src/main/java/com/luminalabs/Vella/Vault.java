package com.luminalabs.Vella;
import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import java.security.*;
import java.security.spec.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.IOException;

class Vault {
    private final SharedPreferences p;
    Vault(Context c) { p = c.getSharedPreferences("vault", 0); }

    private static KeyStore store() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return ks;
    }
    private PublicKey publicKey() throws Exception {
        if (!store().containsAlias("vault_rsa")) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder("vault_rsa", KeyProperties.PURPOSE_DECRYPT)
                .setDigests("SHA-256").setEncryptionPaddings("OAEPPadding")
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(30, KeyProperties.AUTH_BIOMETRIC_STRONG
                    | KeyProperties.AUTH_DEVICE_CREDENTIAL).build());
            g.generateKeyPair();
        }
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(
            store().getCertificate("vault_rsa").getPublicKey().getEncoded()));
    }
    private SecretKey macKey() throws Exception {
        if (store().containsAlias("fingerprint"))
            return (SecretKey) store().getKey("fingerprint", null);
        KeyGenerator g = KeyGenerator.getInstance("HmacSHA256", "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("fingerprint", KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256).build());
        return g.generateKey();
    }
    private Cipher rsa(int mode, Key k) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(mode, k, new OAEPParameterSpec("SHA-256", "MGF1",
            MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT));
        return c;
    }
    JSONArray list() throws JSONException { return new JSONArray(p.getString("items", "[]")); }

    private SecretKey vaultKey() throws Exception {
        KeyStore ks = store();
        if (ks.containsAlias("vault_aes")) return (SecretKey) ks.getKey("vault_aes", null);
        KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("vault_aes",
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding")
            .setKeySize(256).build());
        return g.generateKey();
    }
    void save(String name, String value, String state) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, vaultKey());
        byte[] plain = value.getBytes("UTF-8");
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(macKey());
        JSONObject o = new JSONObject().put("name", name).put("state", state)
            .put("format", "aes-gcm-v2").put("iv", b64(c.getIV()))
            .put("data", b64(c.doFinal(plain))).put("fp", b64(m.doFinal(plain)))
            .put("created", System.currentTimeMillis()).put("source", state).put("scopes", "unknown");
        JSONArray a = list();
        a.put(o);
        if (!p.edit().putString("items", a.toString()).commit())
            throw new IOException("Android could not persist the encrypted Vault entry");
        JSONArray verified = list();
        if (verified.length() != a.length()
                || !o.optString("fp").equals(verified.getJSONObject(verified.length() - 1).optString("fp")))
            throw new IOException("Vault save verification failed");

    }
    String open(JSONObject o) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        if ("aes-gcm-v2".equals(o.optString("format"))) {
            c.init(Cipher.DECRYPT_MODE, vaultKey(),
                new GCMParameterSpec(128, Base64.decode(o.getString("iv"), 0)));
        } else {
            byte[] k = rsa(Cipher.DECRYPT_MODE, store().getKey("vault_rsa", null))
                .doFinal(Base64.decode(o.getString("key"), 0));
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"),
                new GCMParameterSpec(128, Base64.decode(o.getString("iv"), 0)));
        }
        return new String(c.doFinal(Base64.decode(o.getString("data"), 0)), "UTF-8");
    }
    void setField(int i, String field, Object value) throws JSONException {
        JSONArray a = list();
        a.getJSONObject(i).put(field, value);
        p.edit().putString("items", a.toString()).apply();
    }
    void setExpiry(int i, long time) throws JSONException {
        JSONArray a = list();
        a.getJSONObject(i).put("expires", time);
        p.edit().putString("items", a.toString()).apply();
    }
    void delete(int i) throws JSONException {
        JSONArray a = list();
        a.remove(i);
        p.edit().putString("items", a.toString()).apply();
    }
    private static String b64(byte[] x) { return Base64.encodeToString(x, Base64.NO_WRAP); }
}

