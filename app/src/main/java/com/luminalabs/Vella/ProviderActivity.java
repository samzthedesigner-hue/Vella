package com.luminalabs.Vella;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.*;
import java.net.*;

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
        new AlertDialog.Builder(this).setTitle(p[0] + " setup").setMessage(
            "1. Sign in, or create the account yourself and accept the terms.\n"
            + "2. Complete any verification or CAPTCHA.\n"
            + "3. Create a key with only the scopes you need.\n"
            + "4. Copy it, then tap the save button.").setPositiveButton("OK", null).show();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        Button save = new Button(this);
        save.setText("Copy the " + p[0] + " key, then tap here");
        save.setOnClickListener(v -> capture());
        root.addView(save);
        if (!p[2].isEmpty()) {
            Button guide = new Button(this);
            guide.setText("Guide me");
            guide.setOnClickListener(v -> startActivity(new Intent(this, BrowserActivity.class)
                .setData(Uri.parse(p[1])).putExtra("goal", "Create a new key with minimum scopes")));
            root.addView(guide);
        }
        setContentView(root);
        if (p[2].isEmpty()) { // Google: Custom Tab over the app
            Button open = new Button(this);
            open.setText("Open " + p[0]);
            open.setOnClickListener(v -> customTab());
            root.addView(open);
            customTab();
            return;
        }
        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                String h = r.getUrl().getHost();
                if (h == null || !"https".equals(r.getUrl().getScheme())) return true;
                for (String d : p[2].split(","))
                    if (h.equals(d) || h.endsWith("." + d)) return false;
                return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        web.loadUrl(p[1]);
    }
    private void customTab() {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(p[1]));
        Bundle x = new Bundle();
        x.putBinder("android.support.customtabs.extra.SESSION", null);
        i.putExtras(x);
        startActivity(i);
    }
    private void capture() {
        ClipboardManager c = getSystemService(ClipboardManager.class);
        ClipData d = c.getPrimaryClip();
        String t = d == null ? "" : String.valueOf(d.getItemAt(0).getText()).trim();
        if (t.length() < 16 || t.matches("(?s).*\\s.*")) { toast("No key copied"); return; }
        c.clearPrimaryClip();
        new Thread(() -> {
            String state = "validation unavailable", scopes = null;
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(p[3]).openConnection();
                h.setInstanceFollowRedirects(false);
                h.setRequestProperty(p[4], p[4].equals("Authorization") ? "Bearer " + t : t);
                if (p[0].equals("Anthropic")) h.setRequestProperty("anthropic-version", "2023-06-01");
                int code = h.getResponseCode();
                scopes = h.getHeaderField("X-OAuth-Scopes");
                if (code == 200) state = "valid";
                else if (code == 401) state = "invalid";
            } catch (Exception ignored) {}
            String msg;
            try {
                Vault vault = new Vault(this);
                vault.save(p[0] + " key", t, state);
                int last = vault.list().length() - 1;
                vault.setField(last, "source", p[1]);
                if (scopes != null) vault.setField(last, "scopes", scopes);
                new Db(this).log("Saved " + p[0] + " key: " + state);
                msg = "Saved: " + state;
            } catch (Exception e) { msg = "Save failed"; }
            String m = msg;
            runOnUiThread(() -> toast(m));
        }).start();
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}

