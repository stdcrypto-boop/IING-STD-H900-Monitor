package id.iing.h900;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class BoltTransport implements BoltClient.Api, AutoCloseable {
    private static final String HOST = "192.168.0.1";
    private final ConnectivityManager cm;
    private volatile boolean closed;
    private HttpURLConnection active;

    @Override public synchronized void close() {
        closed = true;
        if (active != null) active.disconnect();
    }

    private static Network boltNetwork(ConnectivityManager cm) throws IOException {
        InetAddress admin = InetAddress.getByName(HOST);
        Network local = null;
        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities capabilities = cm.getNetworkCapabilities(network);
            if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties properties = cm.getLinkProperties(network);
            if (properties == null) continue;
            for (RouteInfo route : properties.getRoutes()) {
                InetAddress gateway = route.getGateway();
                if (route.isDefaultRoute() && admin.equals(gateway)) return network;
                if (!route.isDefaultRoute() && (gateway == null || gateway.isAnyLocalAddress())
                        && route.getDestination().contains(admin)) {
                    local = network;
                }
            }
        }
        return local;
    }


    private final Network network;
    private final URI origin = URI.create("http://" + HOST);
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);

    BoltTransport(Context context) throws IOException {
        cm = context.getSystemService(ConnectivityManager.class);
        network = boltNetwork(cm);
        if (network == null) throw new IOException("Hubungkan HP ke WIFI 2 STD terlebih dahulu.");
    }

    @Override public void clearSession() {
        cookies.getCookieStore().removeAll();
    }

    @Override public JSONObject request(String path, Map<String, String> body) throws Exception {
        if (closed || Thread.currentThread().isInterrupted() || !network.equals(boltNetwork(cm))) {
            throw new IOException("Wi-Fi Bolt tidak aktif");
        }
        URI target = origin.resolve(path);
        HttpURLConnection connection = (HttpURLConnection) network.openConnection(target.toURL(), java.net.Proxy.NO_PROXY);
        try {
            synchronized (this) {
                if (closed) throw new IOException("Pemeriksaan dihentikan");
                active = connection;
            }
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(4000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setRequestProperty("Pragma", "no-cache");
            connection.setRequestProperty("Referer", origin + "/index.html");
            connection.setRequestProperty("Accept", "application/json, text/plain");
            for (Map.Entry<String, List<String>> header : cookies.get(target, Collections.emptyMap()).entrySet()) {
                for (String value : header.getValue()) connection.addRequestProperty(header.getKey(), value);
            }
            if (body != null) {
                StringBuilder form = new StringBuilder();
                for (Map.Entry<String, String> field : body.entrySet()) {
                    if (form.length() > 0) form.append('&');
                    form.append(BoltClient.encode(field.getKey())).append('=').append(BoltClient.encode(field.getValue()));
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
            synchronized (this) { if (active == connection) active = null; }
        }
    }
}
