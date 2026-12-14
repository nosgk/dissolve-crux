package com.dissolvecrux.unity;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Android Foreground Media Playback Service ensuring rock-solid lock-screen background
 * audio playback of the native C++20 AAudio DSP engine even when UnityPlayerActivity sleeps.
 */
public final class DissolvePlaybackService extends Service {
    public static final String CHANNEL_ID = "dissolve_playback_channel";
    public static final int NOTIFICATION_ID = 7742;

    public static final String ACTION_START_PLAYING = "com.dissolvecrux.unity.ACTION_START_PLAYING";
    public static final String ACTION_PAUSE = "com.dissolvecrux.unity.ACTION_PAUSE";
    public static final String ACTION_RESUME = "com.dissolvecrux.unity.ACTION_RESUME";
    public static final String ACTION_STOP = "com.dissolvecrux.unity.ACTION_STOP";
    public static final String EXTRA_TITLE = "extra_title";

    private static volatile boolean sIsPlaying = false;
    private static volatile String sCurrentTitle = "\u6eb6\u54cd ASMR 3D";

    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private PowerManager.WakeLock wakeLock;
    private boolean noisyRegistered = false;

    private final BroadcastReceiver becomingNoisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                handlePause(true);
            }
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS ||
            focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            handlePause(true);
        }
    };

    public static void syncStateFromUnity(Context context, boolean playing, String presetTitle) {
        if (context == null) return;
        sCurrentTitle = (presetTitle != null && !presetTitle.isEmpty()) ? presetTitle : "\u6eb6\u54cd ASMR 3D";
        Intent intent = new Intent(context, DissolvePlaybackService.class);
        intent.setAction(playing ? ACTION_START_PLAYING : ACTION_PAUSE);
        intent.putExtra(EXTRA_TITLE, sCurrentTitle);
        try {
            if (playing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Throwable ignored) {}
    }

    public static void stopServiceFromUnity(Context context) {
        if (context == null) return;
        try {
            context.stopService(new Intent(context, DissolvePlaybackService.class));
        } catch (Throwable ignored) {}
    }

    public static boolean isServicePlaying() {
        return sIsPlaying;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DissolveCrux::AudioPlaybackLock");
            wakeLock.setReferenceCounted(false);
        }
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent != null) ? intent.getAction() : null;
        if (intent != null && intent.hasExtra(EXTRA_TITLE)) {
            String t = intent.getStringExtra(EXTRA_TITLE);
            if (t != null && !t.isEmpty()) sCurrentTitle = t;
        }
        if (ACTION_START_PLAYING.equals(action)) {
            handlePlaying(false);
        } else if (ACTION_RESUME.equals(action)) {
            handlePlaying(true);
        } else if (ACTION_PAUSE.equals(action)) {
            handlePause(true);
        } else if (ACTION_STOP.equals(action)) {
            handlePause(true);
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void handlePlaying(boolean triggerNativeResume) {
        requestAudioFocus();
        registerNoisyReceiver();
        acquireWakeLock();
        if (triggerNativeResume) {
            DissolveNativeBridge.resumeFromNotification();
        }
        sIsPlaying = true;
        Notification notif = buildNotification(true);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notif);
            }
        } catch (Throwable ignored) {
            try {
                startForeground(NOTIFICATION_ID, notif);
            } catch (Throwable ignored2) {}
        }
    }

    private void handlePause(boolean triggerNativePause) {
        if (triggerNativePause) {
            DissolveNativeBridge.pauseFromNotification();
        }
        sIsPlaying = false;
        unregisterNoisyReceiver();
        releaseWakeLock();
        abandonAudioFocus();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(NOTIFICATION_ID, buildNotification(false));
            } catch (Throwable ignored) {}
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "\u79bb\u7ebf\u58f0\u666f\u540e\u53f0\u64ad\u653e",
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("Dissolve ASMR 3D Offline Native Audio");
            ch.setSound(null, null);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(boolean playing) {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent contentPi = (launch != null)
            ? PendingIntent.getActivity(this, 0, launch, piFlags)
            : null;

        Intent toggleIntent = new Intent(this, DissolvePlaybackService.class);
        toggleIntent.setAction(playing ? ACTION_PAUSE : ACTION_RESUME);
        PendingIntent togglePi = PendingIntent.getService(this, 1, toggleIntent, piFlags);

        Intent stopIntent = new Intent(this, DissolvePlaybackService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent, piFlags);

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);

        builder.setSmallIcon(android.R.drawable.ic_media_play)
               .setContentTitle(sCurrentTitle)
               .setContentText(playing
                   ? "\u6b63\u5728\u540e\u53f0\u64ad\u653e \u00b7 C++20 AAudio"
                   : "\u5df2\u6682\u505c \u00b7 \u70b9\u51fb\u7ee7\u7eed\u64ad\u653e")
               .setOngoing(playing)
               .setOnlyAlertOnce(true)
               .addAction(
                   playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                   playing ? "\u6682\u505c" : "\u64ad\u653e",
                   togglePi
               )
               .addAction(android.R.drawable.ic_menu_close_clear_cancel, "\u5173\u95ed", stopPi);

        if (contentPi != null) {
            builder.setContentIntent(contentPi);
        }
        return builder.build();
    }

    private void requestAudioFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (focusRequest == null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusListener)
                    .build();
            }
            audioManager.requestAudioFocus(focusRequest);
        }
    }

    private void abandonAudioFocus() {
        if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    private void registerNoisyReceiver() {
        if (!noisyRegistered) {
            try {
                IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(becomingNoisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    registerReceiver(becomingNoisyReceiver, filter);
                }
                noisyRegistered = true;
            } catch (Throwable ignored) {}
        }
    }

    private void unregisterNoisyReceiver() {
        if (noisyRegistered) {
            try {
                unregisterReceiver(becomingNoisyReceiver);
            } catch (Throwable ignored) {}
            noisyRegistered = false;
        }
    }

    private void acquireWakeLock() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            try {
                wakeLock.acquire(8 * 60 * 60 * 1000L); // up to 8h sleep session
            } catch (Throwable ignored) {}
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Throwable ignored) {}
        }
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        unregisterNoisyReceiver();
        releaseWakeLock();
        abandonAudioFocus();
        sIsPlaying = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
