package id.iing.h900;

import org.json.JSONObject;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

final class BoltRecovery {
    static final String SSID = "05052005";
    static final String GET = "/goform/goform_get_cmd_process";
    static final String SET = "/goform/goform_set_cmd_process";
    static final int LIMIT = 3;

    interface Api {
        JSONObject request(String path, Map<String, String> body) throws Exception;
        boolean hasSession();
        void clearSession();
    }

    interface Reporter {
        void update(String status, boolean history);
    }

    private final Api api;
    private int attempts;
    private long nextAttempt;
    private boolean pending;

    BoltRecovery(Api api) {
        this.api = api;
    }

    void check(String adminBase64, long now, Reporter report) throws Exception {
        String status = readSession(adminBase64, "loginfo,sta_ip_status").optString("sta_ip_status");
        if ("connect".equals(status)) {
            boolean recovered = pending;
            attempts = 0;
            nextAttempt = 0;
            pending = false;
            report.update(recovered ? "Bolt tersambung kembali" : "Bolt tersambung", recovered);
            return;
        }
        if ("connecting".equals(status)) {
            report.update("Bolt sedang menyambung", false);
            return;
        }
        if (!"disconnect".equals(status)) {
            report.update("Status STA tidak dikenali. Reconnect ditahan.", false);
            return;
        }
        if (attempts >= LIMIT) {
            report.update("Batas percobaan tercapai. Nonaktifkan dan aktifkan untuk mencoba lagi.", false);
            return;
        }
        if (now < nextAttempt) {
            report.update("Bolt terputus. Menunggu jeda percobaan berikutnya.", false);
            return;
        }
        // Reserve an attempt before fetching the profile. Failed reads must also back off.
        attempts++;
        nextAttempt = now + (30_000L << (attempts - 1));
        JSONObject profiles = readSession(adminBase64, "loginfo,wifi_profile,wifi_profile1,wifi_profile2,wifi_profile3,wifi_profile4,wifi_profile5");
        Map<String, String> command = reconnectForm(profiles);
        if (command == null) {
            report.update("Profil Prolink tersimpan tidak ditemukan.", true);
            return;
        }
        String confirmed = readSession(adminBase64, "loginfo,sta_ip_status").optString("sta_ip_status");
        if (!"disconnect".equals(confirmed)) {
            attempts--;
            nextAttempt = 0;
            report.update("Status Bolt berubah. Reconnect dilewati.", false);
            return;
        }
        pending = true;
        report.update("Mengirim reconnect Bolt (" + attempts + "/" + LIMIT + ")", true);
        JSONObject response = api.request(SET, command);
        report.update("success".equals(response.optString("result"))
                ? "Bolt menerima perintah. Menunggu status connect."
                : "Bolt tidak menerima perintah reconnect.", true);
    }

    private JSONObject readSession(String adminBase64, String fields) throws Exception {
        if (!api.hasSession()) login(adminBase64);
        JSONObject result = read(fields);
        if ("no".equals(result.optString("loginfo"))) {
            api.clearSession();
            login(adminBase64);
            result = read(fields);
            if ("no".equals(result.optString("loginfo"))) throw new IOException("Sesi admin Bolt ditolak");
        }
        return result;
    }

    private void login(String adminBase64) throws Exception {
        Map<String, String> body = baseForm("LOGIN");
        body.put("password", adminBase64);
        JSONObject response = api.request(SET, body);
        if (!"0".equals(response.optString("result")) || !api.hasSession()) {
            api.clearSession();
            throw new IOException("Login Bolt gagal atau cookie sesi tidak diterima");
        }
    }

    private JSONObject read(String fields) throws Exception {
        return api.request(GET + "?isTest=false&multi_data=1&cmd=" + encode(fields), null);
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
                if (fields.length != 9 || !SSID.equals(fields[4]) || fields[0].isEmpty()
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
