package com.kiendaik.ktool;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "ktool_prefs";
    private static final String KEY_TOKEN = "ttc_token";
    private static final String KEY_DELAY = "ttc_delay";
    private static final String KEY_JOB_IDX = "ttc_job_idx";

    private EditText edtToken;
    private Spinner spJobType;
    private EditText edtDelay;
    private Button btnAccessibility;
    private Button btnStart;
    private Button btnStop;
    private TextView tvStatus;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TtcWorker activeWorker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        edtToken = findViewById(R.id.edtToken);
        spJobType = findViewById(R.id.spJobType);
        edtDelay = findViewById(R.id.edtDelay);
        btnAccessibility = findViewById(R.id.btnAccessibility);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        tvStatus = findViewById(R.id.tvStatus);

        String[] jobTypes = {"Sub Chéo Thường", "Sub Chéo VIP"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                jobTypes
        );
        spJobType.setAdapter(adapter);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        edtToken.setText(prefs.getString(KEY_TOKEN, ""));
        edtDelay.setText(prefs.getString(KEY_DELAY, "5"));
        int savedJobIdx = prefs.getInt(KEY_JOB_IDX, 0);
        if (savedJobIdx >= 0 && savedJobIdx < jobTypes.length) {
            spJobType.setSelection(savedJobIdx);
        }

        btnAccessibility.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            startActivity(intent);
        });

        btnStart.setOnClickListener(v -> startTool());
        btnStop.setOnClickListener(v -> stopTool());
    }

    private void startTool() {
        String token = edtToken.getText().toString().trim();
        if (token.isEmpty()) {
            appendStatus("Vui lòng nhập token trước khi chạy.");
            return;
        }

        if (FollowAccessibilityService.getInstance() == null) {
            appendStatus("Chưa bật Dịch vụ Trợ năng! Bấm nút 1 để bật.");
            return;
        }

        String delayStr = edtDelay.getText().toString().trim();
        int delaySec = 5;
        try {
            delaySec = Integer.parseInt(delayStr);
        } catch (NumberFormatException ignored) {
        }

        int jobIdx = spJobType.getSelectedItemPosition();
        boolean isVip = (jobIdx == 1);

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(KEY_TOKEN, token)
                .putString(KEY_DELAY, String.valueOf(delaySec))
                .putInt(KEY_JOB_IDX, jobIdx)
                .apply();

        if (activeWorker != null) {
            activeWorker.stop();
        }

        btnStart.setEnabled(false);
        tvStatus.setText("Trạng thái: Đang khởi động...");

        final int finalDelay = delaySec;
        activeWorker = new TtcWorker(this, token, isVip, finalDelay, new TtcWorker.Listener() {
            @Override
            public void onLog(String message) {
                mainHandler.post(() -> appendStatus(message));
            }

            @Override
            public void onFinished(String reason) {
                mainHandler.post(() -> {
                    appendStatus(reason);
                    btnStart.setEnabled(true);
                });
            }
        });

        executor.execute(() -> activeWorker.runLoop());
    }

    private void stopTool() {
        if (activeWorker != null) {
            activeWorker.stop();
        }
        btnStart.setEnabled(true);
        appendStatus("Đang dừng tool...");
    }

    private void appendStatus(String line) {
        String current = tvStatus.getText().toString();
        if (current.length() > 1800) {
            current = current.substring(current.length() - 1200);
        }
        tvStatus.setText(current + "\n" + line);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (activeWorker != null) {
            activeWorker.stop();
        }
        executor.shutdownNow();
    }
}
