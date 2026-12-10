package radio.yl3ask.ft8yl;

import android.content.Context;
import android.provider.Settings;
import android.util.Base64;

import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

public class EncryptionUtil {

    // Android ID is the basis for the key
    public static String getAndroidId(Context context) {
        return Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
    }

    // Derive an AES key from the Android ID
    public static SecretKey generateKeyFromAndroidId(String androidId) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] key = sha.digest(androidId.getBytes("UTF-8"));
        byte[] keyBytes = new byte[16];
        System.arraycopy(key, 0, keyBytes, 0, keyBytes.length); // AES key must be 16, 24 or 32 bytes
        return new SecretKeySpec(keyBytes, "AES");
    }

    // Encrypt password
    public static String encryptPassword(String password, Context context) throws Exception {
        String androidId = getAndroidId(context);
        SecretKey secretKey = generateKeyFromAndroidId(androidId);

        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey);
        byte[] encryptedValue = cipher.doFinal(password.getBytes("UTF-8"));

        return Base64.encodeToString(encryptedValue, Base64.DEFAULT);
    }

    // Decrypt password
    public static String decryptPassword(String encryptedPassword, Context context) throws Exception {
        String androidId = getAndroidId(context);
        SecretKey secretKey = generateKeyFromAndroidId(androidId);

        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, secretKey);
        byte[] decryptedValue = cipher.doFinal(Base64.decode(encryptedPassword, Base64.DEFAULT));

        return new String(decryptedValue, "UTF-8");
    }
}
