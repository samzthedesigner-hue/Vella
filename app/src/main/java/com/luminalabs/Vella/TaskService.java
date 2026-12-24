package com.luminalabs.Vella;
import android.app.*;
import android.content.*;
import android.os.Build;

public final class TaskService extends Service {
    static final String CHANNEL = "vella_tasks";
    static final String START = "com.luminalabs.Vella.TASK_START";
    static final String STOP = "com.luminalabs.Vella.TASK_STOP";
    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Vella tasks",
                NotificationManager.IMPORTANCE_LOW);
            c.setDescription("Shows when Vella is working in the background");
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent open = new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(this, 41, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = b.setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Vella is working")
            .setContentText("Your task is running; tap to return to Vella.")
            .setContentIntent(tap).setOngoing(true).setOnlyAlertOnce(true).build();
        startForeground(41, n);
        return START_STICKY;
    }
    static void start(Context c) {
        Intent i = new Intent(c, TaskService.class).setAction(START);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }
    static void stop(Context c) {
        c.stopService(new Intent(c, TaskService.class));
    }
    static void completed(Context c, boolean success) {
        Intent open = new Intent(c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 42, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        Notification n = b.setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(success ? "Vella task completed" : "Vella task needs attention")
            .setContentText(success ? "Your task has finished." : "Your task stopped with an error.")
            .setContentIntent(tap).setAutoCancel(true).build();
        getManager(c).notify(42, n);
    }
    private static NotificationManager getManager(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }
    @Override public android.os.IBinder onBind(Intent i) { return null; }
}