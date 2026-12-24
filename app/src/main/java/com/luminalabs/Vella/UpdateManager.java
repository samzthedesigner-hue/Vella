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
import java.security.MessageDigest;
import java.util.Locale;

final class UpdateManager {
    private static final String API = "https://api.github.com/repos/samzthedesigner-hue/Vella/releases/latest";
    private static final long MAX_APK_BYTES = 150000000L;
    private UpdateManager() {}

    static void check(MainActivity activity) {
        new Thread(() -> {
            try {
                JSONObject release = requestJson(API);
                String tag = release.optString("tag_name");
                int latest = version(tag);
                int installed = (int) activity.getPackageManager()\n                    .getPackageInfo(activity.getPackageName(), 0).getLongVersionCode();
                if (latest <= installed) {
                    activity.runOnUiThread(() -> Toast.makeText(activity,
                        "Vella is up to date (v" + installed + ").", Toast.LENGTH_LONG).show());
                    return;
                }
                JSONArray assets = release.optJSONArray("assets");
                String apkUrl = null, checksumUrl = null;
                long size = -1;
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    String name = asset.optString("name");
                    if ("app-release.apk".equals(name)) {
                        apkUrl = asset.optString("browser_download_url");
                        size = asset.optLong("size", -1);
                    } else if ("app-release.sha256".equals(name)) {
                        checksumUrl = asset.optString("browser_download_url");
                    }
                }
                if (apkUrl == null || checksumUrl == null)
                    throw new IOException("The latest release is missing the APK or its SHA-256 checksum.");
                if (size <= 0 || size >= MAX_APK_BYTES)
                    throw new IOException("Update rejected: APK size is missing or reaches Vella's 150 MB limit.");
                String finalApkUrl = apkUrl, finalChecksumUrl = checksumUrl;
                long apkSize = size;
                activity.runOnUiThread(() -> new AlertDialog.Builder(activity)
                    .setTitle("Vella update available")
                    .setMessage("Version " + tag + " is available. Download and verify it directly from GitHub?")
                    .setNegativeButton("Later", null)
                    .setPositiveButton("Update", (d, w) -> install(activity, finalApkUrl, finalChecksumUrl, apkSize))
                    .show());
            } catch (Exception e) {
                showError(activity, e.getMessage());
            }
        }).start();
    }

    private static JSONObject requestJson(String url) throws Exception {
        HttpURLConnection c = openTrusted(url);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        int code = c.getResponseCode();
        String body = readText(code < 400 ? c.getInputStream() : c.getErrorStream());
        c.disconnect();
        if (code < 200 || code >= 300)
            throw new IOException("GitHub release lookup failed (HTTP " + code + "). The repository must be public for token-free updates.");
        return new JSONObject(body);
    }

    private static int version(String tag) throws IOException {
        try { return Integer.parseInt(tag.replaceFirst("^[^0-9]*", "")); }
        catch (Exception e) { throw new IOException("Unrecognised GitHub release tag: " + tag); }
    }

    private static void install(MainActivity activity, String apkUrl, String checksumUrl, long expectedSize) {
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
                HttpURLConnection sumConn = openTrusted(checksumUrl);
                int sumCode = sumConn.getResponseCode();
                if (sumCode < 200 || sumCode >= 300) throw new IOException("Could not download the release checksum.");
                String checksumText = readText(sumConn.getInputStream()).trim();
                sumConn.disconnect();
                String expectedSha = checksumText.split("\\s+")[0].toLowerCase(Locale.ROOT);
                if (!expectedSha.matches("[0-9a-f]{64}"))
                    throw new IOException("The release SHA-256 checksum is invalid.");

                HttpURLConnection c = openTrusted(apkUrl);
                int code = c.getResponseCode();
                if (code < 200 || code >= 300) throw new IOException("GitHub APK download failed (HTTP " + code + ").");
                PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName("com.luminalabs.Vella");
                sessionId = installer.createSession(params);
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (PackageInstaller.Session session = installer.openSession(sessionId);
                     InputStream in = c.getInputStream();
                     OutputStream out = session.openWrite("vella-update.apk", 0, expectedSize)) {
                    byte[] buffer = new byte[16384];
                    long total = 0;
                    for (int n; (n = in.read(buffer)) != -1;) {
                        total += n;
                        if (total >= MAX_APK_BYTES) throw new IOException("Downloaded APK reached Vella's 150 MB safety limit.");
                        digest.update(buffer, 0, n);
                        out.write(buffer, 0, n);
                    }
                    if (total != expectedSize) throw new IOException("APK download was incomplete. Please retry.");
                    String actualSha = hex(digest.digest());
                    if (!expectedSha.equals(actualSha))
                        throw new IOException("APK checksum verification failed. The update was not installed.");
                    session.fsync(out);
                    Intent result = new Intent(activity, InstallStatusReceiver.class);
                    result.setAction("com.luminalabs.Vella.INSTALL_STATUS");
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                    PendingIntent pending = PendingIntent.getBroadcast(activity, sessionId, result, flags);
                    session.commit(pending.getIntentSender());
                } finally {
                    c.disconnect();
                }
                activity.runOnUiThread(() -> Toast.makeText(activity,
                    "GitHub update downloaded and checksum verified. Android will ask you to confirm installation.", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                if (sessionId >= 0) try { activity.getPackageManager().getPackageInstaller().abandonSession(sessionId); } catch (Exception ignored) {}
                showError(activity, e.getMessage());
            }
        }).start();
    }

    private static HttpURLConnection openTrusted(String address) throws Exception {
        URL current = new URL(address);
        for (int redirects = 0; redirects < 6; redirects++) {
            String host = current.getHost().toLowerCase(Locale.ROOT);
            if (!(host.equals("github.com") || host.equals("api.github.com")
                    || host.endsWith(".github.com") || host.endsWith(".githubusercontent.com")))
                throw new IOException("GitHub returned an untrusted update host.");
            HttpURLConnection c = (HttpURLConnection) current.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(120000);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = c.getHeaderField("Location");
                c.disconnect();
                if (location == null) throw new IOException("GitHub redirect did not include a destination.");
                current = new URL(current, location);
                continue;
            }
            return c;
        }
        throw new IOException("Too many redirects while contacting GitHub.");
    }

    private static String readText(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192];
            for (int n; (n = input.read(b)) != -1;) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private static void showError(MainActivity activity, String detail) {
        String message = detail == null ? "Update check failed." : detail;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing()) return;
            new AlertDialog.Builder(activity).setTitle("Vella update")
                .setMessage(message).setPositiveButton("OK", null).show();
        });
    }
}
