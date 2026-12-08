package com.stereoswap;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    public static final String EXTRA_AUTOSTART = "autostart";
    private static final int REQ_PERMS = 1;
    private static final int REQ_CAPTURE = 2;

    private boolean autoStart;
    private TextView status;
    private Button toggle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void handleIntent(Intent intent) {
        autoStart = intent != null && intent.getBooleanExtra(EXTRA_AUTOSTART, false);
        if (autoStart && !SwapService.running) startFlow();
    }

    private void buildUi() {
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Stereo Swap");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(18);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        toggle = new Button(this);
        toggle.setTextSize(18);
        toggle.setOnClickListener(v -> {
            if (SwapService.running) {
                startService(new Intent(this, SwapService.class).setAction(SwapService.ACTION_STOP));
                toggle.postDelayed(this::refresh, 300);
            } else {
                startFlow();
            }
        });
        root.addView(toggle);

        // ---------------- test section
        TextView testTitle = new TextView(this);
        testTitle.setText("\nTEST");
        testTitle.setTypeface(Typeface.DEFAULT_BOLD);
        testTitle.setTextSize(16);
        root.addView(testTitle);

        TextView testInfo = new TextView(this);
        testInfo.setTextSize(15);
        testInfo.setText("These beeps play directly (never swapped). With normal earphones, \"LEFT beep\" "
            + "is heard in the left ear. If you hear a beep in BOTH ears, the phone's Mono audio "
            + "setting is on (Settings → Accessibility → Audio) - turn it off.");
        root.addView(testInfo);

        LinearLayout row = new LinearLayout(this);
        Button left = new Button(this);
        left.setText("LEFT beep");
        left.setOnClickListener(v -> playBeep(true));
        Button right = new Button(this);
        right.setText("RIGHT beep");
        right.setOnClickListener(v -> playBeep(false));
        row.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(row);

        diag = new TextView(this);
        diag.setTextSize(15);
        diag.setPadding(0, pad / 2, 0, 0);
        root.addView(diag);
        diag.post(diagTick);

        TextView help = new TextView(this);
        help.setTextSize(15);
        help.setPadding(0, pad, 0, 0);
        help.setText(
            "Swaps the left and right audio channels so earphones wired the wrong way sound correct.\n\n" +
            "QUICK TOGGLE\nSwipe down twice from the top of the screen, tap the pencil (edit) icon, " +
            "and drag the \"Swap L/R\" tile into your quick settings. Tap it to turn swapping on or off.\n\n" +
            "When you turn it on, Android asks to allow recording/casting. Choose \"Entire screen\" " +
            "(nothing is recorded or saved - the app only reads the audio and plays it back swapped).\n\n" +
            "ORIGINAL AUDIO\nThe app mutes the original audio automatically for music players that announce " +
            "themselves (many do). For apps like YouTube or Chrome, give the app one extra permission once, " +
            "from a computer with ADB (or a free app like Shizuku / LADB on the phone):\n\n" +
            "adb shell pm grant com.stereoswap android.permission.DUMP\n\n" +
            "Status of that permission: " + (hasDump() ? "GRANTED" : "not granted") + "\n\n" +
            "NOTE: Some apps block audio capture (for example some banking or DRM video apps). " +
            "Their sound can't be swapped.");
        root.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    private TextView diag;

    private final Runnable diagTick = new Runnable() {
        @Override public void run() {
            if (diag == null) return;
            StringBuilder sb = new StringBuilder();
            if (monoSettingOn()) sb.append("⚠ Mono audio is ON in your phone settings. Turn it OFF, "
                + "otherwise nothing can be heard in stereo.\n\n");
            if (SwapService.running) {
                double l = SwapService.levelL, r = SwapService.levelR, d = SwapService.levelDiff;
                double loud = Math.max(l, r);
                sb.append(String.format(java.util.Locale.US,
                    "Captured sound   L: %.0f   R: %.0f   L-R difference: %.0f\n", l, r, d));
                if (loud < 30) sb.append("→ No sound captured right now. Play some music.");
                else if (d < loud * 0.03) sb.append("→ The sound Android gives the app is MONO "
                    + "(left and right are identical), so there is nothing to swap. Try a stereo test video, "
                    + "e.g. search YouTube for \"left right stereo test\".");
                else sb.append("→ Sound is STEREO and is being swapped.");
            } else {
                sb.append("Turn the swap ON and play music to see if the captured sound is stereo.");
            }
            diag.setText(sb.toString());
            diag.postDelayed(this, 500);
        }
    };

    private boolean monoSettingOn() {
        try {
            return android.provider.Settings.System.getInt(getContentResolver(), "master_mono", 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    /** 1 second 660 Hz beep in only one channel. */
    private void playBeep(boolean leftChannel) {
        int rate = 48000, frames = rate;
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            double env = Math.min(1.0, Math.min(i, frames - i) / 2400.0);
            short s = (short) (Math.sin(2 * Math.PI * 660 * i / rate) * 12000 * env);
            pcm[i * 2 + (leftChannel ? 0 : 1)] = s;
        }
        android.media.AudioTrack t = new android.media.AudioTrack.Builder()
            .setAudioAttributes(new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(new android.media.AudioFormat.Builder()
                .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate)
                .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(pcm.length * 2)
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .build();
        t.write(pcm, 0, pcm.length);
        t.play();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(t::release, 1500);
    }

    private boolean hasDump() {
        return checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED;
    }

    private void refresh() {
        if (status == null) return;
        status.setText(SwapService.running ? "Swap is ON  (L ⇄ R)" : "Swap is OFF");
        toggle.setText(SwapService.running ? "Turn OFF" : "Turn ON");
        status.setGravity(Gravity.START);
    }

    private void startFlow() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMS);
            return;
        }
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != REQ_PERMS) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startFlow();
        } else {
            status.setText("Audio permission is needed to swap the channels.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode == RESULT_OK && data != null) {
            Intent svc = new Intent(this, SwapService.class)
                .setAction(SwapService.ACTION_START)
                .putExtra(SwapService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(SwapService.EXTRA_DATA, data);
            startForegroundService(svc);
            if (autoStart) {
                finish();
                return;
            }
        }
        toggle.postDelayed(this::refresh, 400);
    }
}
