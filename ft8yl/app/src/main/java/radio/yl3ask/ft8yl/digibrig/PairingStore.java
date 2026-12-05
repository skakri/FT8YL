package radio.yl3ask.ft8yl.digibrig;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores authenticated pairing material encrypted by Android Keystore outside backups. */
public final class PairingStore {
    private static final String ALIAS = "digibrig-pairing-v1";
    private static final int MAX_FILE = 80 * 1024;
    private final AtomicFile file;

    public static final class SavedPairing {
        public final String address;
        public final PairingMaterial material;
        SavedPairing(String address, PairingMaterial material) {
            this.address = address;
            this.material = material;
        }
    }

    public PairingStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "digibrig-pairing"));
    }

    public synchronized void save(String address, PairingMaterial pairing) throws IOException {
        FileOutputStream stream = null;
        try {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            DataOutputStream plain = new DataOutputStream(data);
            byte[] cert = pairing.certificateDer();
            plain.writeUTF(address);
            plain.writeInt(cert.length);
            plain.write(cert);
            plain.writeUTF(pairing.token());
            plain.flush();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            byte[] encrypted = cipher.doFinal(data.toByteArray());
            byte[] nonce = cipher.getIV();
            stream = file.startWrite();
            DataOutputStream output = new DataOutputStream(stream);
            output.writeByte(1);
            output.writeByte(nonce.length);
            output.write(nonce);
            output.write(encrypted);
            output.flush();
            file.finishWrite(stream);
        } catch (GeneralSecurityException | IOException error) {
            if (stream != null) file.failWrite(stream);
            throw new IOException("Could not save Digibrig pairing", error);
        }
    }

    public synchronized SavedPairing load() throws IOException {
        if (!file.getBaseFile().exists()) return null;
        try (FileInputStream stream = file.openRead()) {
            byte[] bytes = readLimited(stream, MAX_FILE);
            DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
            if (input.readUnsignedByte() != 1) throw new IOException("Unknown pairing format");
            int nonceLength = input.readUnsignedByte();
            if (nonceLength != 12 || input.available() <= nonceLength) throw new IOException("Invalid pairing data");
            byte[] nonce = new byte[nonceLength];
            input.readFully(nonce);
            byte[] encrypted = new byte[input.available()];
            input.readFully(encrypted);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, nonce));
            DataInputStream plain = new DataInputStream(new ByteArrayInputStream(cipher.doFinal(encrypted)));
            String address = plain.readUTF();
            int certLength = plain.readInt();
            if (certLength <= 0 || certLength > 64 * 1024 || certLength > plain.available())
                throw new IOException("Invalid saved certificate");
            byte[] cert = new byte[certLength];
            plain.readFully(cert);
            String token = plain.readUTF();
            if (plain.available() != 0) throw new IOException("Invalid pairing data");
            PairingMaterial material = PairingMaterial.read(new ByteArrayInputStream(cert),
                    new ByteArrayInputStream(token.getBytes(StandardCharsets.UTF_8)));
            return new SavedPairing(address, material);
        } catch (GeneralSecurityException error) {
            throw new IOException("Could not unlock Digibrig pairing", error);
        }
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(ALIAS, null);
        if (existing != null) return existing;
        if (!create) throw new GeneralSecurityException("Pairing key is unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    private static byte[] readLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new IOException("Pairing data is too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }
}
