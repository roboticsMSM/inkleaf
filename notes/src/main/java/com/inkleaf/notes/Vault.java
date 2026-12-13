package com.inkleaf.notes;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps one secret (the Google sign-in, or the Claude API key), encrypted with a key that never leaves
 * the tablet. It is not part of backups.
 */
final class Vault {
    private final String alias;
    private final SharedPreferences prefs;

    Vault(Context context, String name) {
        alias = "inkleaf_" + name;
        prefs = context.getSharedPreferences("vault_" + name, Context.MODE_PRIVATE);
    }

    void save(String token) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] sealed = c.doFinal(token.getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                    .putString("iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                    .putString("token", Base64.encodeToString(sealed, Base64.NO_WRAP))
                    .apply();
        } catch (Exception ex) {
            throw new IllegalStateException("could not store it", ex);
        }
    }

    /** The saved token, or null when signed out. */
    String load() {
        String iv = prefs.getString("iv", null), sealed = prefs.getString("token", null);
        if (iv == null || sealed == null) return null;
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(sealed, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            Log.e("Inkleaf", "stored secret cannot be read", ex);
            return null;
        }
    }

    void clear() {
        prefs.edit().clear().apply();
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return g.generateKey();
    }
}
