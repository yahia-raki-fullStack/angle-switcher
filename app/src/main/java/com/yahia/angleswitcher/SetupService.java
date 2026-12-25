package com.yahia.angleswitcher;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.muntashirakon.adb.android.AdbMdns;

/**
 * One-time setup. Pairs with this phone's Wireless debugging and grants this app the permission it
 * needs. The code is typed in a notification, because Android closes the pairing pop-up when the
 * user leaves it.
 */
public final class SetupService extends Service {
    private static final String TAG = "DriverSetup";
    private static final String CHANNEL = "setup";
    private static final String ACTION_CODE = "com.yahia.angleswitcher.CODE";
    private static final String KEY_CODE = "code";
    private static final int PROGRESS_ID = 1;
    private static final int RESULT_ID = 2;

    /** Told on the main thread when setup ends, so an open screen can update. */
    static Runnable onFinished;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private AdbMdns pairingSearch;
    private volatile int pairingPort = -1;

    static void start(Context context) {
        context.startForegroundService(new Intent(context, SetupService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                CHANNEL, "Setup", NotificationManager.IMPORTANCE_HIGH));
        pairingSearch = new AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING,
                (address, port) -> pairingPort = port);
        pairingSearch.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Bundle reply = intent == null ? null : RemoteInput.getResultsFromIntent(intent);
        if (reply == null) {
            startForeground(PROGRESS_ID, askForCode(
                    "Tap \"Pair device with pairing code\", then type the 6 digits here."));
            return START_NOT_STICKY;
        }
        String code = String.valueOf(reply.getCharSequence(KEY_CODE)).replaceAll("\\D", "");
        if (code.length() != 6) {
            startForeground(PROGRESS_ID, askForCode("The code has 6 digits. Try again."));
            return START_NOT_STICKY;
        }
        startForeground(PROGRESS_ID, message("Setting up…", "This takes a few seconds.").build());
        worker.execute(() -> setUp(code));
        return START_NOT_STICKY;
    }

    private void setUp(String code) {
        try (LocalAdb adb = new LocalAdb(this)) {
            int port = waitForPairingPort();
            if (port <= 0) {
                retry("Pairing pop-up not found. Keep it open, check Wi-Fi, then type the code again.");
                return;
            }
            try {
                if (!adb.pair("127.0.0.1", port, code)) throw new IllegalStateException("Not paired");
            } catch (Exception e) {
                Log.w(TAG, "Pairing failed", e);
                retry("That code did not work. Open the pop-up again and type the new code.");
                return;
            }
            if (!adb.connectTls(this, 15000)) {
                retry("Paired, but could not connect. Turn Wireless debugging off and on, then try again.");
                return;
            }
            String output = adb.run("pm grant " + getPackageName() + " "
                    + Manifest.permission.WRITE_SECURE_SETTINGS + " 2>&1");
            if (waitForPermission()) {
                // No longer needed, and safer off.
                Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", 0);
                finish("Setup complete", "Tap to choose drivers. Wireless debugging was turned off.");
            } else if (output.contains("SecurityException")) {
                finish("One more switch is needed", "In Developer options, turn on "
                        + "\"USB debugging (Security settings)\", then start the setup again.");
            } else {
                Log.w(TAG, "Grant failed: " + output);
                finish("Setup did not work", output.isEmpty() ? "Start the setup again." : output);
            }
        } catch (Exception e) {
            Log.w(TAG, "Setup failed", e);
            retry("Something went wrong (" + e.getMessage() + "). Open the pop-up and try again.");
        }
    }

    private int waitForPairingPort() throws InterruptedException {
        for (int i = 0; i < 40 && pairingPort <= 0; i++) Thread.sleep(250);
        return pairingPort;
    }

    private boolean waitForPermission() throws InterruptedException {
        for (int i = 0; i < 12; i++) {
            if (checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                    == PackageManager.PERMISSION_GRANTED) return true;
            Thread.sleep(250);
        }
        return false;
    }

    private void retry(String text) {
        getSystemService(NotificationManager.class).notify(PROGRESS_ID, askForCode(text));
    }

    private void finish(String title, String text) {
        getSystemService(NotificationManager.class).notify(RESULT_ID,
                message(title, text).setAutoCancel(true).build());
        getMainExecutor().execute(() -> {
            if (onFinished != null) onFinished.run();
        });
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Notification askForCode(String text) {
        // Mutable, because Android adds the typed code to this intent.
        PendingIntent send = PendingIntent.getForegroundService(this, 1,
                new Intent(this, SetupService.class).setAction(ACTION_CODE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        Notification.Action action = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_notification), "Enter code", send)
                .addRemoteInput(new RemoteInput.Builder(KEY_CODE).setLabel("6-digit code").build())
                .build();
        return message("Enter the pairing code", text).addAction(action).build();
    }

    private Notification.Builder message(String title, String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(open);
    }

    @Override
    public void onDestroy() {
        pairingSearch.stop();
        worker.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
