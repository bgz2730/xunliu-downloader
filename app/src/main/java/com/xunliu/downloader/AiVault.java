package com.xunliu.downloader;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import android.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 令牌保险柜（2.30.28）。
 *
 * <p>要解决的问题：用户自己填的 API Key 以明文躺在 SharedPreferences 里，root 过的机器或者
 * 备份文件拉出来就是一把可用的密钥。这里改成 **AndroidKeyStore 里的 AES/GCM**：
 * 密钥由系统 Keystore 生成、绑定本机、不可导出；prefs 里只存 {@code v1:base64(iv|密文)}。
 *
 * <p>装到别的机器或清数据后 Keystore 里那把密钥就没了，密文解不开 —— 那是预期行为，
 * 解不开就当没填，回落到内置 key。
 *
 * <p>另外给内置 key 一个轻混淆（XOR + Base64）：它必须随包走，做不到真正保密，
 * 只求别让人 {@code strings} 一把就抄走。注意这不是安全边界，只挡顺手。
 */
public final class AiVault {

    private static final String ALIAS = "xunliu_ai_key";
    private static final String PREFIX = "v1:";
    private static final int SEED = 0x37;

    private AiVault() {
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            kg.generateKey();
        }
        return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
    }

    /** 明文 → {@code v1:base64(iv|密文)}。失败返回空串（调用方当作没填）。 */
    public static String seal(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            return PREFIX + Base64.encodeToString(all, Base64.NO_WRAP);
        } catch (Throwable e) {
            return "";
        }
    }

    /** 密文 → 明文。不是 v1 格式或解不开，返回空串。 */
    public static String open(String enc) {
        if (enc == null || !enc.startsWith(PREFIX)) return "";
        try {
            byte[] all = Base64.decode(enc.substring(PREFIX.length()), Base64.NO_WRAP);
            int ivLen = 12;
            byte[] iv = new byte[ivLen];
            byte[] ct = new byte[all.length - ivLen];
            System.arraycopy(all, 0, iv, 0, ivLen);
            System.arraycopy(all, ivLen, ct, 0, ct.length);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Throwable e) {
            return "";
        }
    }

    /** 内置 key 的还原（XOR + Base64）。 */
    public static String deob(String b64) {
        try {
            byte[] b = Base64.decode(b64, Base64.NO_WRAP);
            for (int i = 0; i < b.length; i++) b[i] = (byte) (b[i] ^ SEED);
            return new String(b, StandardCharsets.UTF_8);
        } catch (Throwable e) {
            return "";
        }
    }

    /** 仅供调试：生成随机 IV 用，别的地方也别用错。 */
    static byte[] iv() {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        return iv;
    }
}
