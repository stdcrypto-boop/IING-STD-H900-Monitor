package id.iing.h900;

import org.json.JSONObject;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class BoltRecoveryTest {
    private static final class Fixture implements BoltRecovery.Api {
        final Queue<String> status = new ArrayDeque<>();
        final List<Map<String, String>> writes = new ArrayList<>();
        boolean authenticated;
        int logins;
        String profile = "Other,0,0,4,00000000,WPA2PSK,CCMP,wrong,1;" +
                "Prolink Internet,0,0,4,05052005,WPA2PSK,CCMP,synthetic&key+82,2";

        @Override public JSONObject request(String path, Map<String, String> body) throws Exception {
            if (body != null && "LOGIN".equals(body.get("goformId"))) {
                assertEquals("dGVzdA==", body.get("password"));
                logins++;
                authenticated = true;
                return new JSONObject().put("result", "0");
            }
            if (body != null) {
                assertEquals(BoltRecovery.SET, path);
                writes.add(body);
                return new JSONObject().put("result", "success");
            }
            assertTrue(path.startsWith(BoltRecovery.GET));
            if (!authenticated) return new JSONObject().put("loginfo", "no");
            if (path.contains("wifi_profile")) return new JSONObject().put("loginfo", "ok").put("wifi_profile2", profile);
            return new JSONObject().put("loginfo", "ok").put("sta_ip_status", status.remove()).put("wifi_sta_connection","1").put("ap_station_mode","wifi_pref").put("ppp_status","ppp_disconnected").put("EX_SSID1","05052005");
        }

        @Override public boolean hasSession() { return authenticated; }
        @Override public void clearSession() { authenticated = false; }
    }

    private static void poll(BoltRecovery recovery, Fixture api, long now, String... statuses) throws Exception {
        api.status.addAll(Arrays.asList(statuses));
        recovery.check("dGVzdA==", now, message -> {});
        assertTrue(api.status.isEmpty());
    }

    @Test public void keepsConnectedConnectingAndUnknownStatesReadOnly() throws Exception {
        Fixture api = new Fixture();
        BoltRecovery recovery = new BoltRecovery(api);
        poll(recovery, api, 0, "connect");
        poll(recovery, api, 10000, "connecting");
        poll(recovery, api, 20000, "");
        assertEquals(1, api.logins);
        assertTrue(api.writes.isEmpty());
    }

    @Test public void exactProfileProducesTheTestedReconnectFields() throws Exception {
        Fixture api = new Fixture();
        poll(new BoltRecovery(api), api, 0, "disconnect", "disconnect");
        Map<String, String> form = api.writes.get(0);
        assertEquals(new HashSet<>(Arrays.asList("isTest", "goformId", "EX_SSID1", "EX_AuthMode",
                "EX_EncrypType", "EX_DefaultKeyID", "EX_WEPKEY", "EX_WPAPSK1", "EX_wifi_profile")), form.keySet());
        assertEquals("WLAN_SET_STA_CON", form.get("goformId"));
        assertEquals("false", form.get("isTest"));
        assertEquals("05052005", form.get("EX_SSID1"));
        assertEquals("WPA2PSK", form.get("EX_AuthMode"));
        assertEquals("CCMP", form.get("EX_EncrypType"));
        assertEquals("2", form.get("EX_DefaultKeyID"));
        assertEquals("synthetic&key+82", form.get("EX_WEPKEY"));
        assertEquals("synthetic&key+82", form.get("EX_WPAPSK1"));
        assertEquals("Prolink Internet", form.get("EX_wifi_profile"));
        assertEquals("synthetic%26key%2B82", BoltRecovery.encode(form.get("EX_WPAPSK1")));
    }

    @Test public void rechecksBeforeWriteAndSkipsMissingCredentials() throws Exception {
        Fixture api = new Fixture();
        BoltRecovery recovery = new BoltRecovery(api);
        poll(recovery, api, 0, "disconnect", "connecting");
        api.profile = "Other,0,0,4,00000000,WPA2PSK,CCMP,0,1";
        poll(recovery, api, 10000, "disconnect");
        assertTrue(api.writes.isEmpty());
    }

    @Test public void backsOffAndCapsAttemptsUntilConnected() throws Exception {
        Fixture api = new Fixture();
        BoltRecovery recovery = new BoltRecovery(api);
        poll(recovery, api, 0, "disconnect", "disconnect");
        poll(recovery, api, 10000, "disconnect");
        poll(recovery, api, 30000, "disconnect", "disconnect");
        poll(recovery, api, 80000, "disconnect");
        poll(recovery, api, 90000, "disconnect", "disconnect");
        poll(recovery, api, 300000, "disconnect");
        assertEquals(3, api.writes.size());
        poll(recovery, api, 310000, "connect");
        poll(recovery, api, 320000, "disconnect", "disconnect");
        assertEquals(4, api.writes.size());
    }
}
