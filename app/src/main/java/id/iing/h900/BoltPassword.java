package id.iing.h900;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class BoltPassword {
    private static final String ALIAS = "bolt-admin-password-v1";

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("bolt_recovery", Context.MODE_PRIVATE);
    }

    static void save(Context context, String password) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            generator.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, (SecretKey) store.getKey(ALIAS, null));
        byte[] encrypted = cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
        preferences(context).edit().putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)).apply();
    }

    static String loadBase64(Context context) throws Exception {
        SharedPreferences prefs = preferences(context);
        String value = prefs.getString("ciphertext", null);
        String iv = prefs.getString("iv", null);
        if (value == null || iv == null) return null;
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, (SecretKey) store.getKey(ALIAS, null),
                new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
        byte[] password = cipher.doFinal(Base64.decode(value, Base64.NO_WRAP));
        try {
            return Base64.encodeToString(password, Base64.NO_WRAP);
        } finally {
            java.util.Arrays.fill(password, (byte) 0);
        }
    }
}
