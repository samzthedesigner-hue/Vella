package com.luminalabs.Vella;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import dalvik.system.InMemoryDexClassLoader;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;

// Isolated process: no app files, no permissions, no network
public class SandboxService extends Service {
    @Override public IBinder onBind(Intent i) {
        return new Messenger(new Handler(Looper.getMainLooper(), m -> {
            Messenger to = m.replyTo;
            Bundle in = m.getData();
            new Thread(() -> {
                String out;
                try {
                    byte[] dex = in.getByteArray("dex");
                    String input = in.getString("input");
                    out = dex == null ? shell(input) : plugin(dex, input);
                } catch (Throwable e) { out = "Sandbox error: " + e; }
                Bundle b = new Bundle();
                b.putString("out", out.length() > 4000 ? out.substring(0, 4000) : out);
                Message r = Message.obtain();
                r.setData(b);
                try { to.send(r); } catch (RemoteException ignored) {}
            }).start();
            return true;
        })).getBinder();
    }
    // Plugin contract: public class Plugin { public static String run(String input) }
    private String plugin(byte[] dex, String input) throws Exception {
        ClassLoader l = new InMemoryDexClassLoader(ByteBuffer.wrap(dex), getClassLoader());
        return String.valueOf(l.loadClass("Plugin").getMethod("run", String.class).invoke(null, input));
    }
    private String shell(String cmd) throws Exception {
        java.lang.Process p = new ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (Reader r = new InputStreamReader(p.getInputStream())) {
                char[] b = new char[1024];
                for (int n; (n = r.read(b)) > 0 && out.length() < 4000; ) out.append(b, 0, n);
            } catch (IOException ignored) {}
        });
        reader.start();
        if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroyForcibly();
        reader.join(1000);
        return out.toString();
    }
    @Override public boolean onUnbind(Intent i) {
        android.os.Process.killProcess(android.os.Process.myPid());
        return false;
    }
}

