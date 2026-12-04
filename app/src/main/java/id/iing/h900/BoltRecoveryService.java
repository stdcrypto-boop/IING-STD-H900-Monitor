package id.iing.h900;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.*;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;

public final class BoltRecoveryService extends Service {
    static final String STOP = "id.iing.h900.BOLT_STOP";
    private static final String CHANNEL = "bolt_recovery";
    private static final String HOST = "192.168.0.1";
    private static final int NOTIFICATION = 40;
    private static volatile boolean running;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    private Network bound;
    private BoltRecovery recovery;
    private long nextErrorRetry;
    private String lastProblem = "";
    private volatile boolean destroyed;

    static boolean isRunning() {
        return running;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                        "Bolt Auto Recovery", NotificationManager.IMPORTANCE_LOW));
            }
            running = true;
            startForeground(NOTIFICATION, notification("Menunggu Wi-Fi Bolt"));
            executor.scheduleWithFixedDelay(this::poll, 0, 10, TimeUnit.SECONDS);
        }
        return START_NOT_STICKY;
    }

    private void poll() {
        if (destroyed || Thread.currentThread().isInterrupted()) return;
        try {
            Network wifi = boltNetwork();
            if (wifi == null) {
                publish("Menunggu Wi-Fi dengan gateway Bolt 192.168.0.1", false);
                return;
            }
            if (!wifi.equals(bound)) {
                bound = wifi;
                recovery = new BoltRecovery(new Transport(wifi));
                nextErrorRetry = 0;
            }
            long now = SystemClock.elapsedRealtime();
            if (now < nextErrorRetry) return;
            String password;
            try {
                password = BoltPassword.loadBase64(this);
            } catch (Exception invalidKey) {
                password = null;
            }
            if (password == null) {
                problem("Password admin belum tersedia. Simpan ulang di menu Bolt.");
                return;
            }
            recovery.check(password, now, this::publish);
            lastProblem = "";
        } catch (Exception failure) {
            if (destroyed || Thread.currentThread().isInterrupted()) return;
            String message = failure.getMessage();
            problem("Login Bolt gagal atau cookie sesi tidak diterima".equals(message)
                    || "Sesi admin Bolt ditolak".equals(message) ? message
                    : "Komunikasi Bolt gagal. Periksa sambungan Wi-Fi.");
        }
    }

    private void problem(String message) {
        nextErrorRetry = SystemClock.elapsedRealtime() + 60_000L;
        publish(message, !message.equals(lastProblem));
        lastProblem = message;
    }

    private Network boltNetwork() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities capabilities = cm.getNetworkCapabilities(network);
            if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties properties = cm.getLinkProperties(network);
            if (properties == null) continue;
            for (RouteInfo route : properties.getRoutes()) {
                InetAddress gateway = route.getGateway();
                if (route.isDefaultRoute() && gateway != null && HOST.equals(gateway.getHostAddress())) {
                    return network;
                }
            }
        }
        return null;
    }

    private void publish(String status, boolean history) {
        if (destroyed) return;
        SharedPreferences prefs = BoltPassword.preferences(this);
        SharedPreferences.Editor editor = prefs.edit().putString("status", status);
        if (history) {
            JSONArray items;
            try {
                items = new JSONArray(prefs.getString("history", "[]"));
            } catch (Exception invalid) {
                items = new JSONArray();
            }
            JSONArray recent = new JSONArray();
            for (int i = Math.max(0, items.length() - 24); i < items.length(); i++) {
                recent.put(items.optString(i));
            }
            recent.put(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(new Date()) + " — " + status);
            editor.putString("history", recent.toString());
        }
        editor.apply();
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(status));
    }

    private Notification notification(String message) {
        PendingIntent open = PendingIntent.getActivity(this, 40, new Intent(this, BoltActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 41, new Intent(this, BoltRecoveryService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return builder.setContentTitle("BOLT AUTO RECOVERY")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message))
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Nonaktifkan", stop)
                .build();
    }

    @Override public void onDestroy() {
        destroyed = true;
        running = false;
        executor.shutdownNow();
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private final class Transport implements BoltRecovery.Api {
        private final Network network;
        private final URI origin = URI.create("http://" + HOST);
        private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);

        Transport(Network network) {
            this.network = network;
        }

        @Override public boolean hasSession() {
            for (HttpCookie cookie : cookies.getCookieStore().getCookies()) {
                if (!cookie.hasExpired()) return true;
            }
            return false;
        }

        @Override public void clearSession() {
            cookies.getCookieStore().removeAll();
        }

        @Override public JSONObject request(String path, Map<String, String> body) throws Exception {
            if (destroyed || Thread.currentThread().isInterrupted() || !network.equals(boltNetwork())) {
                throw new IOException("Wi-Fi Bolt tidak aktif");
            }
            URI target = origin.resolve(path);
            HttpURLConnection connection = (HttpURLConnection) network.openConnection(target.toURL(), java.net.Proxy.NO_PROXY);
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(3000);
                connection.setReadTimeout(4000);
                connection.setUseCaches(false);
                connection.setRequestProperty("Referer", origin + "/index.html");
                connection.setRequestProperty("Accept", "application/json, text/plain");
                for (Map.Entry<String, List<String>> header : cookies.get(target, Collections.emptyMap()).entrySet()) {
                    for (String value : header.getValue()) connection.addRequestProperty(header.getKey(), value);
                }
                if (body != null) {
                    StringBuilder form = new StringBuilder();
                    for (Map.Entry<String, String> field : body.entrySet()) {
                        if (form.length() > 0) form.append('&');
                        form.append(BoltRecovery.encode(field.getKey())).append('=').append(BoltRecovery.encode(field.getValue()));
                    }
                    byte[] payload = form.toString().getBytes(StandardCharsets.UTF_8);
                    connection.setRequestMethod("POST");
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    connection.setFixedLengthStreamingMode(payload.length);
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(payload);
                    } finally {
                        Arrays.fill(payload, (byte) 0);
                    }
                }
                int status = connection.getResponseCode();
                if (status == 401 || status == 403) {
                    clearSession();
                    return new JSONObject().put("loginfo", "no");
                }
                if (status != 200) throw new IOException("HTTP Bolt gagal");
                cookies.put(target, connection.getHeaderFields());
                try (InputStream input = connection.getInputStream();
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[2048];
                    for (int read; (read = input.read(buffer)) != -1; ) {
                        if (output.size() + read > 65_536) throw new IOException("Respons Bolt terlalu besar");
                        output.write(buffer, 0, read);
                    }
                    return new JSONObject(output.toString("UTF-8").trim());
                }
            } finally {
                connection.disconnect();
            }
        }
    }
}
