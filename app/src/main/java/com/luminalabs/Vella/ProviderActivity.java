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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        Button save = new Button(this);
        save.setText("Copy the " + p[0] + " key, then tap here");
        save.setOnClickListener(v -> capture());
        root.addView(save);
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
            String state = "validation unavailable";
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(p[3]).openConnection();
                h.setInstanceFollowRedirects(false);
                h.setRequestProperty(p[4], p[4].equals("Authorization") ? "Bearer " + t : t);
                if (p[0].equals("Anthropic")) h.setRequestProperty("anthropic-version", "2023-06-01");
                int code = h.getResponseCode();
                if (code == 200) state = "valid";
                else if (code == 401) state = "invalid";
            } catch (Exception ignored) {}
            String msg;
            try {
                new Vault(this).save(p[0] + " key", t, state);
                new Db(this).log("Saved " + p[0] + " key: " + state);
                msg = "Saved: " + state;
            } catch (Exception e) { msg = "Save failed"; }
            String m = msg;
            runOnUiThread(() -> toast(m));
        }).start();
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}