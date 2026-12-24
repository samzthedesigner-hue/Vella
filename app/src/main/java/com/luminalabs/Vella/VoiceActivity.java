package com.luminalabs.Vella;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;
import android.view.ViewGroup;
import androidx.core.app.ActivityCompat;
import java.util.Arrays;

public class VoiceActivity extends Activity {
    private static final int MIC = 71;
    private WebView web;
    private String agentId;
    private String agentName;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        agentId = getIntent().getStringExtra("agent_id");
        agentName = getIntent().getStringExtra("agent_name");
        if (agentId == null || (!agentId.equals("agent_8301m4mvkm43fp3t0g1vqwtdxv75")
                && !agentId.equals("agent_0501makv4d7afw1b4gtggz0f8jkw"))) {
            finish();
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(agentName + " · ElevenLabs voice agent");
        title.setPadding(20, 18, 20, 18);
        root.addView(title);
        web = new WebView(this);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    String host = request.getOrigin().getHost();
                    if (host != null && (host.equals("elevenlabs.io") || host.endsWith(".elevenlabs.io"))
                            && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        String[] allowed = Arrays.stream(request.getResources())
                            .filter(x -> x.equals(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                            .toArray(String[]::new);
                        if (allowed.length > 0) request.grant(allowed);
                        else request.deny();
                    } else request.deny();
                });
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            loadAgent();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
        }
    }

    private void loadAgent() {
        String html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
            + "<body><elevenlabs-convai agent-id='" + agentId + "'></elevenlabs-convai>"
            + "<script src='https://unpkg.com/@elevenlabs/convai-widget-embed' async type='text/javascript'></script>"
            + "</body></html>";
        web.loadDataWithBaseURL("https://elevenlabs.io", html, "text/html", "UTF-8", null);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == MIC && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            loadAgent();
        } else if (requestCode == MIC) {
            Toast.makeText(this, "Microphone permission is required for a voice conversation.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override protected void onDestroy() {
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
        }
        super.onDestroy();
    }
}
