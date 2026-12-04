package id.iing.h900;

import org.json.JSONObject;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

final class BoltClient {
    static final String SSID = "05052005";
    static final String GET = "/goform/goform_get_cmd_process";
    static final String SET = "/goform/goform_set_cmd_process";
    private static final String STATE = "loginfo,wifi_sta_connection,ap_station_mode,sta_ip_status,EX_SSID1,ppp_status,battery_charging,battery_vol_percent,battery_pers";

    interface Api {
        JSONObject request(String path, Map<String, String> body) throws Exception;
        void clearSession();
    }

    enum Link { CONNECTED, DISCONNECTED, CONNECTING, UNKNOWN }

    static final class Status {
        final JSONObject response;
        final Link link;
        final String activeSsid;

        Status(JSONObject response) {
            this.response = response;
            activeSsid = response.optString("EX_SSID1");
            switch (response.optString("sta_ip_status")) {
                case "connect": link = SSID.equals(activeSsid) ? Link.CONNECTED
                        : activeSsid.isEmpty() ? Link.UNKNOWN : Link.DISCONNECTED; break;
                case "disconnect": link = Link.DISCONNECTED; break;
                case "connecting": link = Link.CONNECTING; break;
                default: link = Link.UNKNOWN;
            }
        }

        boolean receiverReady() {
            return "1".equals(response.optString("wifi_sta_connection"))
                    && "wifi_pref".equals(response.optString("ap_station_mode"))
                    && "ppp_disconnected".equals(response.optString("ppp_status"));
        }

        boolean explicitlyDisconnected() {
            return "disconnect".equals(response.optString("sta_ip_status"));
        }

        String battery() {
            String percent = response.optString("battery_vol_percent");
            if (percent.matches("[0-9]{1,3}") && Integer.parseInt(percent) <= 100) return Integer.parseInt(percent) + "%";
            String level = response.optString("battery_pers");
            return level.matches("[0-9]{1,3}") ? "Level " + level + " · persentase tidak tersedia" : "Level belum tersedia";
        }

        String charging() {
            switch (response.optString("battery_charging")) {
                case "1": return "Sedang mengisi daya";
                case "0": return "Tidak mengisi daya";
                default: return "Status pengisian belum tersedia";
            }
        }
    }

    static final class Attempt {
        final Status status;
        final boolean accepted;
        final String message;

        Attempt(Status status, boolean accepted, String message) {
            this.status = status;
            this.accepted = accepted;
            this.message = message;
        }
    }

    private final Api api;

    BoltClient(Api api) { this.api = api; }

    Status status(String adminBase64) throws Exception {
        return new Status(readSession(adminBase64, STATE));
    }

    Attempt connect(String adminBase64) throws Exception {
        Status current = status(adminBase64);
        Attempt skipped = skip(current);
        if (skipped != null) return skipped;

        JSONObject profiles = readSession(adminBase64, "loginfo,wifi_profile,wifi_profile1,wifi_profile2,wifi_profile3,wifi_profile4,wifi_profile5");
        Map<String, String> command = reconnectForm(profiles);
        if (command == null) return new Attempt(current, false, "Profil 05052005 yang tersimpan belum ditemukan.");

        current = status(adminBase64);
        skipped = skip(current);
        if (skipped != null) return skipped;
        boolean accepted = "success".equals(api.request(SET, command).optString("result"));
        return new Attempt(current, accepted, accepted ? "Menunggu konfirmasi dari WIFI 2 STD."
                : "WIFI 2 STD tidak menerima perintah CONNECT.");
    }

    private static Attempt skip(Status status) {
        if (status.link == Link.CONNECTED) return new Attempt(status, false, "Sudah terhubung ke 05052005.");
        if (status.link == Link.CONNECTING) return new Attempt(status, false, "WIFI 2 STD sedang menyambungkan.");
        if (!status.explicitlyDisconnected()) return new Attempt(status, false,
                status.activeSsid.isEmpty() ? "Status belum cukup jelas untuk mengirim CONNECT."
                        : "WIFI 2 STD sedang memakai jaringan lain.");
        if (!status.receiverReady()) return new Attempt(status, false,
                "Receiver, prioritas Wi-Fi, atau mode seluler belum sesuai.");
        return null;
    }

    private JSONObject readSession(String adminBase64, String fields) throws Exception {
        JSONObject result = read(fields);
        if (!"ok".equals(result.optString("loginfo"))) {
            api.clearSession();
            login(adminBase64);
            result = read(fields);
            if (!"ok".equals(result.optString("loginfo"))) throw new IOException("Sesi admin WIFI 2 STD ditolak");
        }
        return result;
    }

    private void login(String adminBase64) throws Exception {
        Map<String, String> body = baseForm("LOGIN");
        body.put("password", adminBase64);
        JSONObject response = api.request(SET, body);
        if (!"0".equals(response.optString("result"))) {
            api.clearSession();
            throw new IOException("Login WIFI 2 STD gagal");
        }
    }

    private JSONObject read(String fields) throws Exception {
        return api.request(GET + "?isTest=false&cmd=" + fields + "&multi_data=1", null);
    }

    private static Map<String, String> baseForm(String action) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("isTest", "false");
        body.put("goformId", action);
        return body;
    }

    static Map<String, String> reconnectForm(JSONObject profiles) {
        for (int slot = 0; slot <= 5; slot++) {
            String key = slot == 0 ? "wifi_profile" : "wifi_profile" + slot;
            for (String entry : profiles.optString(key).split(";", -1)) {
                String[] fields = entry.split(",", -1);
                if (fields.length < 9 || !SSID.equals(fields[4]) || fields[0].isEmpty()
                        || fields[5].isEmpty() || fields[6].isEmpty()) continue;
                String password = "0".equals(fields[7]) ? "" : fields[7];
                if (fields[5].contains("PSK") && password.isEmpty()) continue;
                Map<String, String> action = baseForm("WLAN_SET_STA_CON");
                action.put("EX_SSID1", fields[4]);
                action.put("EX_AuthMode", fields[5]);
                action.put("EX_EncrypType", fields[6]);
                action.put("EX_DefaultKeyID", fields[8]);
                action.put("EX_WEPKEY", password);
                action.put("EX_WPAPSK1", password);
                action.put("EX_wifi_profile", fields[0]);
                return action;
            }
        }
        return null;
    }

    static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8");
    }
}
