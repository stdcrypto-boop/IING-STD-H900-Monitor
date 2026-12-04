package id.iing.h900;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Map;
import java.util.Queue;

import static org.junit.Assert.*;

public class BoltClientTest {
    private static class Device implements BoltClient.Api {
        final Queue<JSONObject> states = new ArrayDeque<>();
        final ArrayList<Map<String, String>> reconnects = new ArrayList<>();
        boolean authenticated;
        boolean loginAccepted = true;
        int logins;

        @Override public JSONObject request(String path, Map<String, String> body) throws Exception {
            if (body != null) {
                assertEquals(BoltClient.SET, path);
                assertEquals("false", body.get("isTest"));
                if ("LOGIN".equals(body.get("goformId"))) {
                    assertEquals("dGVzdA==", body.get("password"));
                    logins++;
                    authenticated = loginAccepted;
                    return new JSONObject().put("result", loginAccepted ? "0" : "1");
                }
                reconnects.add(body);
                return new JSONObject().put("result", "success");
            }
            assertTrue(path.startsWith(BoltClient.GET + "?isTest=false&cmd=loginfo,"));
            assertTrue(path.endsWith("&multi_data=1"));
            if (!authenticated) return new JSONObject().put("loginfo", "no");
            if (path.contains("wifi_profile")) {
                return new JSONObject().put("loginfo", "ok").put("wifi_profile1",
                        "Other,0,0,4,00000000,WPA2PSK,CCMP,synthetic,1;" +
                        "Prolink,0,0,4,05052005,WPA2PSK,CCMP,synthetic&key+82,2,extra");
            }
            return states.remove();
        }

        @Override public void clearSession() { authenticated = false; }

        void state(String status, String ssid) throws Exception {
            states.add(new JSONObject().put("loginfo", "ok").put("wifi_sta_connection", "1")
                    .put("ap_station_mode", "wifi_pref").put("ppp_status", "ppp_disconnected")
                    .put("sta_ip_status", status).put("EX_SSID1", ssid));
        }
    }

    @Test public void verifiesLoginAndStatusWithoutReconnect() throws Exception {
        Device device = new Device();
        device.state("connect", "05052005");
        BoltClient.Status status = new BoltClient(device).status("dGVzdA==");
        assertEquals(BoltClient.Link.CONNECTED, status.link);
        assertEquals(1, device.logins);
        assertTrue(device.reconnects.isEmpty());
    }

    @Test public void skipsConnectForCorrectSsidConnectingOrOtherNetwork() throws Exception {
        Device device = new Device();
        BoltClient client = new BoltClient(device);
        device.state("connect", "05052005");
        device.state("connecting", "");
        device.state("connect", "Another");
        for (int i = 0; i < 3; i++) assertFalse(client.connect("dGVzdA==").accepted);
        assertTrue(device.reconnects.isEmpty());
    }

    @Test public void skipsWhenStatusChangesBeforePost() throws Exception {
        Device device = new Device();
        device.state("disconnect", "");
        device.state("connecting", "");
        assertFalse(new BoltClient(device).connect("dGVzdA==").accepted);
        assertTrue(device.reconnects.isEmpty());
    }

    @Test public void acceptsOneManualPostWithoutReportingConnection() throws Exception {
        Device device = new Device();
        device.state("disconnect", "");
        device.state("disconnect", "");
        BoltClient client = new BoltClient(device);
        BoltClient.Attempt attempt = client.connect("dGVzdA==");
        assertTrue(attempt.accepted);
        assertEquals(BoltClient.Link.DISCONNECTED, attempt.status.link);
        assertEquals(1, device.reconnects.size());
        Map<String, String> form = device.reconnects.get(0);
        assertEquals("WLAN_SET_STA_CON", form.get("goformId"));
        assertEquals("05052005", form.get("EX_SSID1"));
        assertEquals("WPA2PSK", form.get("EX_AuthMode"));
        assertEquals("CCMP", form.get("EX_EncrypType"));
        assertEquals("2", form.get("EX_DefaultKeyID"));
        assertEquals("synthetic&key+82", form.get("EX_WPAPSK1"));
        assertEquals(form.get("EX_WPAPSK1"), form.get("EX_WEPKEY"));
        assertEquals("synthetic%26key%2B82", BoltClient.encode(form.get("EX_WPAPSK1")));
        assertEquals("Prolink", form.get("EX_wifi_profile"));

        device.state("connect", "05052005");
        assertEquals(BoltClient.Link.CONNECTED, client.status("dGVzdA==").link);
        assertEquals(1, device.reconnects.size());
    }

    @Test public void distinguishesMissingStatusFromDisconnectionAndRefreshesEveryTime() throws Exception {
        Device device = new Device();
        BoltClient client = new BoltClient(device);
        device.state("connect", "");
        device.state("disconnect", "05052005");
        device.state("connecting", "");
        device.state("connect", "05052005");
        assertEquals(BoltClient.Link.READ_FAILED, client.status("dGVzdA==").link);
        assertEquals(BoltClient.Link.DISCONNECTED, client.status("dGVzdA==").link);
        assertEquals(BoltClient.Link.CONNECTING, client.status("dGVzdA==").link);
        assertEquals(BoltClient.Link.CONNECTED, client.status("dGVzdA==").link);
    }

    @Test public void allowsManualConnectWhenOptionalReceiverFieldsAreMissing() throws Exception {
        Device device = new Device();
        for (int i = 0; i < 2; i++) {
            device.states.add(new JSONObject().put("loginfo", "ok").put("sta_ip_status", "disconnect"));
        }
        assertTrue(new BoltClient(device).connect("dGVzdA==").accepted);
        assertEquals(1, device.reconnects.size());
    }

    @Test public void reportsBatteryLevelWithoutInventingPercentage() throws Exception {
        BoltClient.Status raw = new BoltClient.Status(new JSONObject()
                .put("battery_vol_percent", "").put("battery_pers", "4").put("battery_charging", "1"));
        assertEquals("Level 4 · persentase tidak tersedia", raw.battery());
        assertEquals("Sedang mengisi daya", raw.charging());
        BoltClient.Status percent = new BoltClient.Status(new JSONObject()
                .put("battery_vol_percent", "63").put("battery_charging", "0"));
        assertEquals("63%", percent.battery());
        assertEquals("Tidak mengisi daya", percent.charging());
    }

    @Test public void failsLoginWithoutSendingReconnect() throws Exception {
        Device device = new Device();
        device.loginAccepted = false;
        try {
            new BoltClient(device).connect("dGVzdA==");
            fail("Expected an explicit login failure");
        } catch (java.io.IOException expected) {
            assertEquals("Login WIFI 2 STD gagal", expected.getMessage());
        }
        assertTrue(device.reconnects.isEmpty());
    }
}
