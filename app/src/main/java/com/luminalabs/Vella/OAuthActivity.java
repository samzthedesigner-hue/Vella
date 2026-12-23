package com.luminalabs.Vella;
import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.*;

// Public-client OAuth with PKCE. Register redirect URI vella://oauth with the provider.
public class OAuthActivity extends Activity {
    private SharedPreferences p;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("oauth", 0);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        String[] hints = {"Authorize URL", "Token URL", "Client ID", "Scopes"};
        String[] keys = {"auth", "token", "client", "scope"};
        EditText[] f = new EditText[4];
        for (int i = 0; i < 4; i++) {
            f[i] = new EditText(this);
            f[i].setHint(hints[i]);
            f[i].setText(p.getString(keys[i], ""));
            root.addView(f[i]);
        }
        Button go = new Button(this);
        go.setText("Sign in");
        go.setOnClickListener(v -> {
            SharedPreferences.Editor e = p.edit();
            for (int i = 0; i < 4; i++) e.putString(keys[i], f[i].getText().toString().trim());
            String verifier = random(), state = random();
            e.putString("verifier", verifier).putString("state", state).apply();
            try {
                if (!p.getString("auth", "").startsWith("https://")
                        || !p.getString("token", "").startsWith("https://")) {
                    toast("HTTPS only");
                    return;
                }
                String challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")));
                Uri u = Uri.parse(p.getString("auth", "")).buildUpon()
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("client_id", p.getString("client", ""))
                    .appendQueryParameter("redirect_uri", "vella://oauth")
                    .appendQueryParameter("scope", p.getString("scope", ""))
                    .appendQueryParameter("state", state)
                    .appendQueryParameter("code_challenge", challenge)
                    .appendQueryParameter("code_challenge_method", "S256").build();
                Intent i = new Intent(Intent.ACTION_VIEW, u);
                Bundle x = new Bundle();
                x.putBinder("android.support.customtabs.extra.SESSION", null);
                startActivity(i.putExtras(x));
            } catch (Exception ex) { toast("Sign in failed"); }
        });
        root.addView(go);
        setContentView(root);
        finishSignIn(getIntent());
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        finishSignIn(i);
    }
    private void finishSignIn(Intent i) {
        Uri u = i.getData();
        if (u == null) return;
        String code = u.getQueryParameter("code");
        if (code == null || !p.getString("state", "-").equals(u.getQueryParameter("state"))) return;
        p.edit().remove("state").apply();
        new Thread(() -> {
            String msg;
            try {
                String body = "grant_type=authorization_code&redirect_uri=" + enc("vella://oauth")
                    + "&code=" + enc(code) + "&client_id=" + enc(p.getString("client", ""))
                    + "&code_verifier=" + enc(p.getString("verifier", ""));
                HttpURLConnection h = (HttpURLConnection) new URL(p.getString("token", "")).openConnection();
                h.setInstanceFollowRedirects(false);
                h.setDoOutput(true);
                h.setRequestProperty("Accept", "application/json");
                try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
                JSONObject t;
                try (java.util.Scanner s = new java.util.Scanner(h.getInputStream(), "UTF-8")) {
                    t = new JSONObject(s.useDelimiter("\\A").next());
                }
                Vault vault = new Vault(this);
                String host = Uri.parse(p.getString("token", "")).getHost();
                vault.save(host + " access token", t.getString("access_token"), "issued");
                if (t.has("refresh_token"))
                    vault.save(host + " refresh token", t.getString("refresh_token"), "issued");
                for (int index = 0; index < vault.list().length(); index++)
                    if (vault.list().getJSONObject(index).getString("name").startsWith(host))
                        vault.setField(index, "scopes", t.optString("scope", "unknown"));
                new Db(this).log("OAuth connected " + host);
                msg = "Connected";
            } catch (Exception e) { msg = "Token exchange failed"; }
            String m = msg;
            runOnUiThread(() -> toast(m));
        }).start();
    }
    private static String enc(String s) throws UnsupportedEncodingException {
        return URLEncoder.encode(s, "UTF-8");
    }
    private static String random() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return b64(b);
    }
    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}

