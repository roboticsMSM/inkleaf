package com.inkleaf.notes;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * Up while sound is being recorded, with a notice saying so: Android stops the microphone of an app that is
 * out of sight unless it has one of these. The recorder itself stays in {@link AudioBar}.
 */
public class AudioService extends Service {
    private static final String CHANNEL = "recording";

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager notices = getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL, "Recording",
                NotificationManager.IMPORTANCE_LOW));
        // Tapping the notice comes back to the notebook as it was left.
        Intent back = getPackageManager().getLaunchIntentForPackage(getPackageName());
        startForeground(1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Inkleaf is recording")
                .setContentIntent(PendingIntent.getActivity(this, 0, back, 0))
                .setOngoing(true)
                .build());
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
