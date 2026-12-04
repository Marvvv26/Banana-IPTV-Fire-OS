package uk.banana.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.Charset;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps playlist passwords encrypted with a key that lives in the Android
 * Keystore (it never leaves the device's secure key storage). Only the
 * ciphertext is written to the app's private preferences.
 */
final class SecureStore {
    private static final String ALIAS = "banana_secrets_v1";
    private static final String PREFS = "banana_secrets";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final SharedPreferences prefs;

    SecureStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9_.-]{1,64}");
    }

    synchronized boolean put(String id, String value) {
        if (!validId(id) || value == null) return false;
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] ct = c.doFinal(value.getBytes(UTF8));
            String blob = "k1:" + Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
            return prefs.edit().putString(id, blob).commit();
        } catch (Exception e) {
            return false;
        }
    }

    synchronized String get(String id) {
        if (!validId(id)) return null;
        String blob = prefs.getString(id, null);
        if (blob == null) return null;
        try {
            String[] p = blob.split(":");
            if (p.length != 3 || !"k1".equals(p[0])) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[1], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(p[2], Base64.NO_WRAP)), UTF8);
        } catch (Exception e) {
            return null;
        }
    }

    synchronized void remove(String id) {
        if (validId(id)) prefs.edit().remove(id).apply();
    }
}
