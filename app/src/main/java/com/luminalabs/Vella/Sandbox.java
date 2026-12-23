package com.luminalabs.Vella;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

class Sandbox {
    // Call from a background thread only
    static String run(Context c, byte[] dex, String input) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        String[] out = {"Timed out"};
        HandlerThread t = new HandlerThread("reply");
        t.start();
        Messenger reply = new Messenger(new Handler(t.getLooper(), m -> {
            out[0] = m.getData().getString("out");
            done.countDown();
            return true;
        }));
        ServiceConnection con = new ServiceConnection() {
            public void onServiceConnected(ComponentName n, IBinder b) {
                Message m = Message.obtain();
                Bundle x = new Bundle();
                x.putByteArray("dex", dex);
                x.putString("input", input);
                m.setData(x);
                m.replyTo = reply;
                try { new Messenger(b).send(m); }
                catch (RemoteException e) { done.countDown(); }
            }
            public void onServiceDisconnected(ComponentName n) { done.countDown(); }
        };
        Context app = c.getApplicationContext();
        app.bindService(new Intent(app, SandboxService.class), con, Context.BIND_AUTO_CREATE);
        done.await(15, TimeUnit.SECONDS);
        app.unbindService(con);
        t.quitSafely();
        return out[0];
    }
}

