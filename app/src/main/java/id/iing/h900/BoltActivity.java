package id.iing.h900;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.*;
import org.json.JSONArray;

public final class BoltActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText password;
    private TextView status;
    private TextView history;
    private Button toggle;
    private boolean starting;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            ui.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding * 2, padding, padding);
        panel.setBackgroundColor(0xff101e22);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(panel);
        setContentView(scroll);
        panel.addView(label("BOLT AUTO RECOVERY", 23));
        panel.addView(label("192.168.0.1  •  Prolink 05052005", 16));
        password = new EditText(this);
        password.setHint("Password admin Bolt");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSingleLine();
        password.setSaveEnabled(false);
        panel.addView(password);
        toggle = new Button(this);
        toggle.setOnClickListener(view -> toggle());
        panel.addView(toggle);
        status = label("", 16);
        panel.addView(status);
        panel.addView(label("Riwayat pemulihan", 20));
        history = label("", 14);
        panel.addView(history);
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        view.setPadding(0, 12, 0, 12);
        return view;
    }

    @Override protected void onStart() {
        super.onStart();
        ui.post(refresh);
    }

    @Override protected void onStop() {
        ui.removeCallbacks(refresh);
        super.onStop();
    }

    private void toggle() {
        Intent service = new Intent(this, BoltRecoveryService.class);
        if (BoltRecoveryService.isRunning()) {
            stopService(service);
            return;
        }
        String entered = password.getText().toString();
        if (entered.isEmpty() && !BoltPassword.preferences(this).contains("ciphertext")) {
            password.setError("Isi password admin Bolt");
            return;
        }
        if (!entered.isEmpty()) {
            try {
                BoltPassword.save(this, entered);
                password.setText("");
            } catch (Exception failure) {
                password.setError("Password tidak dapat disimpan di Android Keystore");
                return;
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 40);
        } else startRecovery();
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code != 40) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) startRecovery();
        else Toast.makeText(this, "Izinkan notifikasi untuk pemulihan di latar belakang", Toast.LENGTH_LONG).show();
    }

    private void startRecovery() {
        Intent service = new Intent(this, BoltRecoveryService.class);
        starting = true;
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
        } catch (RuntimeException failure) {
            Toast.makeText(this, "Tidak dapat menjalankan layanan Bolt", Toast.LENGTH_LONG).show();
        }
        ui.postDelayed(() -> starting = false, 1500);
    }

    private void render() {
        boolean active = BoltRecoveryService.isRunning();
        SharedPreferences prefs = BoltPassword.preferences(this);
        toggle.setEnabled(!starting);
        toggle.setText(active ? "NONAKTIFKAN AUTO RECOVERY" : "AKTIFKAN AUTO RECOVERY");
        password.setEnabled(!active && !starting);
        password.setHint(prefs.contains("ciphertext") ? "Password tersimpan • isi untuk mengganti" : "Password admin Bolt");
        status.setText(active ? prefs.getString("status", "Memulai pemulihan…") : "Nonaktif");
        StringBuilder lines = new StringBuilder();
        try {
            JSONArray events = new JSONArray(prefs.getString("history", "[]"));
            for (int i = events.length() - 1; i >= 0; i--) {
                if (lines.length() > 0) lines.append('\n');
                lines.append(events.optString(i));
            }
        } catch (Exception ignored) { }
        history.setText(lines.length() > 0 ? lines.toString() : "Belum ada peristiwa.");
    }
}
