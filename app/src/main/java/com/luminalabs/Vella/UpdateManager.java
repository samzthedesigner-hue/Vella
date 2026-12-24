package com.luminalabs.Vella;

import android.app.*;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.net.*;

final class UpdateManager {
    private static final String API = "https://api.github.com/repos/samzthedesigner-hue/Vella/releases/latest";
    private UpdateManager() {}

    static void check(MainActivity activity) {
        new Thread(() -> {
            try {
                Vault vault = new Vault(activity);
                JSONArray items = vault.list();
                JSONObject credential = null;
                for (int i = items.length() - 1; i >= 0; i--) {
                    JSONObject candidate = items.getJSONObject(i);
                    String name = candidate.optString("name").toLowerCase();
                    if (name.equals("github key") || name.equals("github token")) {
                        credential = candidate;
                        break;
                    }
                }
                if (credential == null) throw new IOException("Add a GitHub token to Vella's Vault to check private releases.");
                if (!Unlock.await(activity)) throw new IOException("Vault unlock cancelled.");
                String token = vault.open(credential);
                JSONObject release = requestJson(API, token);
                String tag = release.optString("tag_name");
                int latest = version(tag);
                int installed = BuildConfig.VERSION_CODE;
                if (latest <= installed) {
                    activity.runOnUiThread(() -> Toast.makeText(activity,
                        "Vella is up to date (v" + installed + ").", Toast.LENGTH_LONG).show());
                    return;
                }
                JSONArray assets = release.optJSONArray("assets");
                String download = null;
                long size = -1;
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    if ("app-release.apk".equals(asset.optString("name"))) {
                        download = asset.optString("browser_download_url");
                        size = asset.optLong("size", -1);
                        break;
                    }
                }
                if (download == null) throw new IOException("Latest GitHub release has no app-release.apk asset.");
                if (size >= 150000000L) throw new IOException("Update rejected: APK exceeds Vella's 150 MB limit.");
                String url = download;
                long apkSize = size;
                activity.runOnUiThread(() -> new AlertDialog.Builder(activity)
                    .setTitle("Vella update available")
                    .setMessage("Version " + tag + " is available. Download it directly from GitHub and install it?")
                    .setNegativeButton("Later", null)
                    .setPositiveButton("Update", (d, w) -> install(activity, url, token, apkSize))
                    .show());
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Update check failed." : e.getMessage();
                activity.runOnUiThread(() -> new AlertDialog.Builder(activity)
                    .setTitle("Vella update")
                    .setMessage(message)
                    .setPositiveButton("OK", null).show());
            }
        }).start();
    }

    private static JSONObject requestJson(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("Authorization", "Bearer " + token);
        int code = c.getResponseCode();
        InputStream stream = code < 400 ? c.getInputStream() : c.getErrorStream();
        String body = read(stream);
        if (code < 200 || code >= 300)
            throw new IOException("GitHub release lookup failed (HTTP " + code + "). Check that the Vault token can read this private repository.");
        return new JSONObject(body);
    }

    private static int version(String tag) throws IOException {
        try { return Integer.parseInt(tag.replaceFirst("^[^0-9]*", "")); }
        catch (Exception e) { throw new IOException("Unrecognised GitHub release tag: " + tag); }
    }

    private static void install(MainActivity activity, String url, String token, long expectedSize) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity).setTitle("Allow Vella updates")
                .setMessage("Android needs permission to install updates downloaded by Vella. Enable Allow from this source, then tap Check for updates again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open settings", (d, w) -> activity.startActivity(new Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())))).show();
            return;
        }
        new Thread(() -> {
            int sessionId = -1;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(30000);
                c.setReadTimeout(120000);
                c.setRequestProperty("Authorization", "Bearer " + token);
                c.setRequestProperty("Accept", "application/octet-stream");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = c.getHeaderField("Location");
                    c.disconnect();
                    if (location == null) throw new IOException("GitHub did not provide the APK download location.");
                    URL redirected = new URL(location);
                    String host = redirected.getHost().toLowerCase();
                    if (!(host.equals("github.com") || host.endsWith(".github.com")
                            || host.endsWith(".githubusercontent.com")))
                        throw new IOException("GitHub returned an untrusted APK download host.");
                    c = (HttpURLConnection) redirected.openConnection();
                    c.setConnectTimeout(30000);
                    c.setReadTimeout(120000);
                    code = c.getResponseCode();
                }
                if (code < 200 || code >= 300)
                    throw new IOException("GitHub APK download failed (HTTP " + code + ").");
                PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName("com.luminalabs.Vella");
                sessionId = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(sessionId);
                     InputStream in = c.getInputStream();
                     OutputStream out = session.openWrite("vella-update.apk", 0, expectedSize)) {
                    byte[] buffer = new byte[16384];
                    long total = 0;
                    for (int n; (n = in.read(buffer)) != -1;) {
                        total += n;
                        if (total >= 150000000L) throw new IOException("Downloaded APK exceeded the 150 MB safety limit.");
                        out.write(buffer, 0, n);
                    }
                    if (expectedSize > 0 && total != expectedSize)
                        throw new IOException("APK download was incomplete. Please retry.");
                    session.fsync(out);
                    Intent result = new Intent(activity, InstallStatusReceiver.class);
                    result.setAction("com.luminalabs.Vella.INSTALL_STATUS");
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                    PendingIntent pending = PendingIntent.getBroadcast(activity, sessionId, result, flags);
                    session.commit(pending.getIntentSender());
                }
                activity.runOnUiThread(() -> Toast.makeText(activity,
                    "GitHub update downloaded. Android will ask you to confirm installation.", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                if (sessionId >= 0) try { activity.getPackageManager().getPackageInstaller().abandonSession(sessionId); } catch (Exception ignored) {}
                String message = e.getMessage() == null ? "Update installation failed." : e.getMessage();
                activity.runOnUiThread(() -> new AlertDialog.Builder(activity).setTitle("Update failed")
                    .setMessage(message).setPositiveButton("OK", null).show());
            }
        }).start();
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192];
            for (int n; (n = input.read(b)) != -1;) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }
}