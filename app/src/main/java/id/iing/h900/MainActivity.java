package id.iing.h900;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = 0xff071b1b;
    private static final int SURFACE = 0xff102d2c;
    private static final int OUTLINE = 0xff28514d;
    private static final int TEXT = 0xffe5f6f1;
    private static final int MUTED = 0xffa6c9c0;
    private static final int ACCENT = 0xff6be0cb;

    private ExecutorService worker;
    private BoltTransport transport;
    private volatile int generation;
    private TextView connection, detail, battery, charging, indicator;
    private Button connect, refresh, settings;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setFillViewport(true);
        LinearLayout page = column();
        page.setPadding(dp(24), dp(28), dp(24), dp(22));
        scroll.addView(page);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            page.setPadding(dp(24), dp(28) + insets.getSystemWindowInsetTop(),
                    dp(24), dp(22) + insets.getSystemWindowInsetBottom());
            return insets;
        });

        add(page, label("IING-STD WiFi Connect", 25, TEXT, true), 0);
        LinearLayout card = card();
        add(page, card, 24);
        add(card, label("Koneksi Wi-Fi", 14, MUTED, true), 0);

        LinearLayout diagram = new LinearLayout(this);
        diagram.setGravity(Gravity.CENTER_VERTICAL);
        diagram.addView(node("WIFI 2 STD", "Wi-Fi penerima"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        indicator = label(" → ", 27, MUTED, true);
        indicator.setGravity(Gravity.CENTER);
        diagram.addView(indicator);
        diagram.addView(node("05052005", "Wi-Fi sumber"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        add(card, diagram, 18);

        connection = label("", 18, TEXT, true);
        detail = label("", 14, MUTED, false);
        add(card, connection, 18);
        add(card, detail, 6);

        LinearLayout batteryCard = card();
        add(page, batteryCard, 14);
        add(batteryCard, label("Baterai WIFI 2 STD", 14, MUTED, true), 0);
        battery = label("", 20, TEXT, true);
        charging = label("", 14, MUTED, false);
        add(batteryCard, battery, 6);
        add(batteryCard, charging, 4);

        connect = button("CONNECT", ACCENT, BACKGROUND);
        refresh = button("REFRESH STATUS", SURFACE, TEXT);
        settings = button("Password admin", BACKGROUND, ACCENT);
        add(page, connect, 22);
        add(page, refresh, 8);
        add(page, settings, 6);
        connect.setOnClickListener(view -> request(true));
        refresh.setOnClickListener(view -> request(false));
        settings.setOnClickListener(view -> passwordDialog(false));
        render(null, "");
    }

    @Override protected void onStart() {
        super.onStart();
        worker = Executors.newSingleThreadExecutor();
        setBusy(false);
        if (BoltPassword.preferences(this).contains("ciphertext")) request(false);
        else render(null, "Simpan password admin untuk membaca status perangkat.");
    }

    @Override protected void onStop() {
        BoltTransport active;
        synchronized (this) {
            generation++;
            active = transport;
            transport = null;
        }
        ExecutorService closing = worker;
        worker = null;
        if (closing != null) closing.shutdownNow();
        if (active != null) active.close();
        super.onStop();
    }

    private void passwordDialog(boolean connectRequested) {
        EditText entry = new EditText(this);
        entry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        entry.setHint("Password admin WIFI 2 STD");
        entry.setSingleLine(true);
        entry.setSaveEnabled(false);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Password admin")
                .setView(entry).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String password = entry.getText().toString();
            if (password.isEmpty()) {
                entry.setError("Masukkan password admin");
                return;
            }
            try {
                BoltPassword.save(this, password);
                entry.setText("");
                dialog.dismiss();
                request(connectRequested);
            } catch (Exception failure) {
                entry.setError("Password gagal disimpan di Android Keystore");
            }
        }));
        dialog.show();
    }

    private void request(boolean connectRequested) {
        if (worker == null || !refresh.isEnabled()) return;
        if (!BoltPassword.preferences(this).contains("ciphertext")) {
            passwordDialog(connectRequested);
            return;
        }
        int request = ++generation;
        setBusy(true);
        render(null, "Membaca status WIFI 2 STD…");
        worker.execute(() -> {
            try (BoltTransport session = new BoltTransport(this)) {
                synchronized (this) {
                    if (request != generation || Thread.currentThread().isInterrupted()) return;
                    transport = session;
                }
                String password;
                try {
                    password = BoltPassword.loadBase64(this);
                    if (password == null) throw new IllegalStateException();
                } catch (Exception failure) {
                    finish(request, null, "Password admin tidak tersedia. Simpan ulang.", true);
                    return;
                }
                BoltClient client = new BoltClient(session);
                if (!connectRequested) {
                    finish(request, client.status(password), "", true);
                    return;
                }
                BoltClient.Attempt attempt = client.connect(password);
                boolean waiting = attempt.accepted || attempt.status.link == BoltClient.Link.CONNECTING;
                finish(request, attempt.status, attempt.message, !waiting);
                if (!waiting) return;

                BoltClient.Status confirmed = attempt.status;
                long deadline = SystemClock.elapsedRealtime() + 60_000L;
                do {
                    Thread.sleep(3000);
                    if (request != generation) return;
                    try {
                        confirmed = client.status(password);
                    } catch (java.io.IOException temporary) {
                        if (request != generation) return;
                        finish(request, null, "Menunggu respons WIFI 2 STD…", false);
                        continue;
                    }
                    if (confirmed.link == BoltClient.Link.CONNECTED) {
                        finish(request, confirmed, "Koneksi dikonfirmasi oleh perangkat.", true);
                        return;
                    }
                    finish(request, confirmed, "Menunggu konfirmasi koneksi dari perangkat.", false);
                } while (SystemClock.elapsedRealtime() < deadline);
                finish(request, null, "Koneksi belum dikonfirmasi dalam 60 detik. Tekan REFRESH STATUS.", true);
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                String message = failure.getMessage();
                if (!"Login WIFI 2 STD gagal".equals(message) && !"Sesi admin WIFI 2 STD ditolak".equals(message)
                        && !"Wi-Fi Bolt tidak aktif".equals(message)
                        && !"Hubungkan HP ke WIFI 2 STD terlebih dahulu.".equals(message)) {
                    message = "Status perangkat tidak dapat dibaca. Periksa Wi-Fi WIFI 2 STD.";
                }
                finish(request, null, message, true);
            } finally {
                synchronized (this) {
                    if (request == generation) transport = null;
                }
            }
        });
    }

    private void finish(int request, BoltClient.Status status, String message, boolean done) {
        runOnUiThread(() -> {
            if (request != generation || worker == null) return;
            render(status == null ? new BoltClient.Status(new org.json.JSONObject()) : status, message);
            if (done) setBusy(false);
        });
    }

    private void setBusy(boolean busy) {
        refresh.setEnabled(!busy);
        connect.setEnabled(!busy);
        settings.setEnabled(!busy);
        connect.setAlpha(connect.isEnabled() ? 1f : .48f);
        refresh.setAlpha(refresh.isEnabled() ? 1f : .48f);
    }

    private void render(BoltClient.Status status, String message) {
        int color = 0xff9baaa8;
        String text = "●  Status belum diketahui";
        if (status != null) {
            switch (status.link) {
                case CONNECTED: color = 0xff7ce49e; text = "●  Terhubung ke 05052005"; break;
                case DISCONNECTED: color = 0xffff9191; text = "●  Terputus dari 05052005"; break;
                case READ_FAILED: text = "●  Gagal membaca status"; break;
                case CONNECTING: color = 0xffffd17a; text = "●  Sedang menyambungkan"; break;
            }
        }
        connection.setText(text);
        connection.setTextColor(color);
        indicator.setTextColor(color);
        detail.setText(message);
        detail.setVisibility(message.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        battery.setText(status == null ? "Level belum tersedia" : status.battery());
        charging.setText(status == null ? "Status pengisian belum tersedia" : status.charging());
    }

    private LinearLayout node(String title, String caption) {
        LinearLayout view = column();
        view.setPadding(dp(8), dp(12), dp(8), dp(12));
        view.setBackground(shape(BACKGROUND, OUTLINE, 14));
        TextView name = label(title, 16, TEXT, true);
        TextView desc = label(caption, 12, MUTED, false);
        name.setGravity(Gravity.CENTER);
        desc.setGravity(Gravity.CENTER);
        add(view, name, 0);
        add(view, desc, 4);
        return view;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout card() {
        LinearLayout view = column();
        view.setPadding(dp(16), dp(16), dp(16), dp(16));
        view.setBackground(shape(SURFACE, OUTLINE, 20));
        return view;
    }

    private Button button(String title, int background, int foreground) {
        Button view = new Button(this);
        view.setText(title);
        view.setTextColor(foreground);
        view.setAllCaps(false);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setMinHeight(dp(52));
        view.setBackground(shape(background, OUTLINE, 14));
        return view;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), stroke);
        return shape;
    }

    private void add(LinearLayout parent, android.view.View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
