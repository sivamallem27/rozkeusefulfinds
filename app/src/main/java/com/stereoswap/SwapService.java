package com.stereoswap;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.audiofx.AudioEffect;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Captures what other apps are playing, swaps LEFT <-> RIGHT,
 * and plays it back to the earphones. The original sound is muted per app.
 */
public class SwapService extends Service {

    static final String ACTION_START = "com.stereoswap.START";
    static final String ACTION_STOP = "com.stereoswap.STOP";
    static final String EXTRA_RESULT_CODE = "code";
    static final String EXTRA_DATA = "data";

    static volatile boolean running = false;
    /** Live diagnostics of the captured audio (updated about twice a second). */
    static volatile double levelL = 0, levelR = 0, levelDiff = 0;

    private static final String TAG = "StereoSwap";
    private static final String CHANNEL = "swap";
    private static final int NOTIF_ID = 7;
    private static final int RATE = 48000;

    private MediaProjection projection;
    private AudioRecord record;
    private AudioTrack track;
    private Thread audioThread;
    private Thread sessionThread;
    private final SessionMuter muter = new SessionMuter();
    private final Set<Integer> announcedSessions = new HashSet<>();
    private BroadcastReceiver sessionReceiver;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action) || intent == null) {
            stopEverything();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;

        // Must be in the foreground BEFORE asking for the media projection.
        startForegroundCompat();

        int code = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        try {
            projection = mpm.getMediaProjection(code, data);
        } catch (Exception e) {
            Log.e(TAG, "No projection", e);
        }
        if (projection == null) { stopEverything(); return START_NOT_STICKY; }

        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopEverything(); }
        }, new Handler(Looper.getMainLooper()));

        if (!startAudio()) { stopEverything(); return START_NOT_STICKY; }

        running = true;
        startSessionMuting();
        SwapTileService.requestUpdate(this);
        return START_NOT_STICKY;
    }

    // ---------------------------------------------------------------- audio

    private boolean startAudio() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return false;

        AudioPlaybackCaptureConfiguration cfg =
            new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(Process.myUid())          // never capture our own output (no feedback loop)
                .build();

        AudioFormat fmt = new AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build();
        int inMin = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT);

        try {
            record = new AudioRecord.Builder()
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(Math.max(inMin * 2, 7680))
                .setAudioPlaybackCaptureConfig(cfg)
                .build();
        } catch (Exception e) {
            Log.e(TAG, "AudioRecord failed", e);
            return false;
        }

        int outMin = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build())
            .setAudioFormat(new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build())
            .setBufferSizeInBytes(Math.max(outMin * 2, 7680))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build();

        record.startRecording();
        track.play();

        audioThread = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            short[] buf = new short[960 * 2]; // 20 ms of stereo audio
            double sL = 0, sR = 0, sD = 0;
            int frames = 0;
            while (!Thread.currentThread().isInterrupted()) {
                int n = record.read(buf, 0, buf.length);
                if (n <= 0) {
                    if (n < 0) break;
                    continue;
                }
                for (int i = 0; i + 1 < n; i += 2) {
                    double l = buf[i], r = buf[i + 1];
                    sL += l * l; sR += r * r; sD += (l - r) * (l - r);
                }
                frames += n / 2;
                if (frames >= RATE / 2) {
                    levelL = Math.sqrt(sL / frames);
                    levelR = Math.sqrt(sR / frames);
                    levelDiff = Math.sqrt(sD / frames);
                    sL = sR = sD = 0; frames = 0;
                }
                // Samples are interleaved L,R,L,R...  -> swap each pair.
                for (int i = 0; i + 1 < n; i += 2) {
                    short l = buf[i];
                    buf[i] = buf[i + 1];
                    buf[i + 1] = l;
                }
                track.write(buf, 0, n);
            }
        }, "swap-audio");
        audioThread.start();
        return true;
    }

    // ------------------------------------------------- muting the original

    private void startSessionMuting() {
        // 1) Music players that announce their audio session (Spotify, many players).
        sessionReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1);
                String pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
                if (s <= 0 || getPackageName().equals(pkg)) return;
                synchronized (announcedSessions) {
                    if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(i.getAction())) {
                        announcedSessions.add(s);
                        muter.mute(s);
                    } else {
                        announcedSessions.remove(s);
                        muter.unmute(s);
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sessionReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(sessionReceiver, f);

        // 2) Every other app (YouTube, Chrome...) - needs the DUMP permission granted once via ADB.
        if (checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED) {
            sessionThread = new Thread(this::pollSessions, "swap-sessions");
            sessionThread.start();
        }
    }

    private static final Pattern UID = Pattern.compile("u/pid:(\\d+)/");
    private static final Pattern SESSION = Pattern.compile("session(?:Id)?[:=]\\s*(\\d+)");

    private void pollSessions() {
        int myUid = Process.myUid();
        while (!Thread.currentThread().isInterrupted()) {
            Set<Integer> found = new HashSet<>();
            try {
                java.lang.Process p = Runtime.getRuntime().exec(new String[]{"dumpsys", "audio"});
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.contains("u/pid:") || line.contains("state:released")) continue;
                    if (!(line.contains("USAGE_MEDIA") || line.contains("USAGE_GAME")
                        || line.contains("USAGE_UNKNOWN"))) continue;
                    Matcher mu = UID.matcher(line);
                    Matcher ms = SESSION.matcher(line);
                    if (!mu.find() || !ms.find()) continue;
                    if (Integer.parseInt(mu.group(1)) == myUid) continue;
                    int s = Integer.parseInt(ms.group(1));
                    if (s > 0) found.add(s);
                }
                p.destroy();
            } catch (Exception e) {
                Log.w(TAG, "dumpsys failed: " + e);
            }
            for (int s : found) muter.mute(s);
            synchronized (announcedSessions) { found.addAll(announcedSessions); }
            muter.retainOnly(found);
            try { Thread.sleep(1500); } catch (InterruptedException e) { break; }
        }
    }

    // ------------------------------------------------------------ lifecycle

    private void startForegroundCompat() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Stereo swap",
            NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1,
            new Intent(this, SwapService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2,
            new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_swap)
            .setContentTitle("Left/Right swap is ON")
            .setContentText("Tap Stop to return to normal audio")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
            .build();
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
    }

    private synchronized void stopEverything() {
        running = false;
        if (sessionThread != null) { sessionThread.interrupt(); sessionThread = null; }
        if (sessionReceiver != null) {
            try { unregisterReceiver(sessionReceiver); } catch (Exception ignored) { }
            sessionReceiver = null;
        }
        muter.releaseAll();   // original audio comes back
        if (audioThread != null) { audioThread.interrupt(); audioThread = null; }
        if (record != null) { try { record.stop(); } catch (Exception ignored) { } record.release(); record = null; }
        if (track != null) { try { track.stop(); } catch (Exception ignored) { } track.release(); track = null; }
        if (projection != null) { MediaProjection p = projection; projection = null; p.stop(); }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        SwapTileService.requestUpdate(this);
    }

    @Override
    public void onDestroy() {
        if (running || record != null) stopEverything();
        super.onDestroy();
    }
}
