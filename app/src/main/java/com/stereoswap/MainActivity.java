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
