package com.luminalabs.Vella;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.*;

public class ProviderActivity extends Activity {
    private String[] p;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String[] names = new String[Providers.ALL.length];
        for (int i = 0; i < names.length; i++) names[i] = Providers.ALL[i][0];
        new AlertDialog.Builder(this).setTitle("Provider")
            .setItems(names, (d, i) -> show(Providers.ALL[i]))
            .setOnCancelListener(d -> finish()).show();
    }

    private void show(String[] provider) {
        p = provider;
        new AlertDialog.Builder(this).setTitle(p[0] + " setup")
            .setMessage("Vella will open the provider's official page in your browser. "
                + "Sign in with Google or another account, complete CAPTCHA or other human verification, "
                + "and create your API key there. Google sign-in is not supported inside embedded WebViews. "
                + "When finished, return to Vella and copy the key to the Vault.")
            .setPositiveButton("Continue", null).show();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 12, 20, 12);

        Button open = new Button(this);
        open.setText("Sign in / continue in browser");
        open.setOnClickListener(v -> openProviderPage());
        root.addView(open);

        Button returned = new Button(this);
        returned.setText("I've finished — return to Vella");
        returned.setOnClickListener(v -> toast("Welcome back. Copy your API key, then save it in the Vault."));
        root.addView(returned);

        Button capture = new Button(this);
        capture.setText("Copy " + p[0] + " key to Vault");
        capture.setOnClickListener(v -> capture());
        root.addView(capture);

        setContentView(root);
    }

    private void openProviderPage() {
        try {
            Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(p[1]));
            browser.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(browser);
        } catch (Exception e) {
            toast("No browser is available to open the provider page.");
        }
    }

    private void capture() {
        ClipboardManager c = getSystemService(ClipboardManager.class);
        ClipData d = c.getPrimaryClip();
        String t = d == null || d.getItemCount() == 0 ? "" :
            String.valueOf(d.getItemAt(0).coerceToText(this)).trim();
        if (t.length() < 16 || t.matches("(?s).*\\s.*")) {
            toast("No valid API key found in clipboard. Copy the key from the provider first.");
            return;
        }
        c.clearPrimaryClip();
        new Thread(() -> {
            String state = "validation unavailable", scopes = null;
            try {
                java.net.HttpURLConnection h = (java.net.HttpURLConnection)
                    new java.net.URL(p[3]).openConnection();
                h.setConnectTimeout(12000);
                h.setReadTimeout(12000);
                h.setInstanceFollowRedirects(false);
                h.setRequestProperty(p[4], p[4].equals("Authorization") ? "Bearer " + t : t);
                if (p[0].equals("Anthropic")) h.setRequestProperty("anthropic-version", "2023-06-01");
                int code = h.getResponseCode();
                scopes = h.getHeaderField("X-OAuth-Scopes");
                if (code == 200) state = "valid";
                else if (code == 401) state = "invalid";
                h.disconnect();
            } catch (Exception ignored) {}

            String msg;
            try {
                Vault vault = new Vault(this);
                vault.save(p[0] + " key", t, state);
                int last = vault.list().length() - 1;
                vault.setField(last, "source", p[1]);
                if (scopes != null) vault.setField(last, "scopes", scopes);
                new Db(this).log("Saved " + p[0] + " key: " + state);
                msg = "Saved securely in Vault (" + state + ").";
            } catch (Exception e) {
                msg = "Save failed: " + e.getClass().getSimpleName() + " — " + e.getMessage();
            }
            String result = msg;
            runOnUiThread(() -> toast(result));
        }).start();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
