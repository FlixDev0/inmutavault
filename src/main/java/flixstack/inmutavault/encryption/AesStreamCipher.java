package flixstack.inmutavault.encryption;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;

public class AesStreamCipher {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int IV_LENGTH_BYTES = 12;

    public CipherOutputStream wrap(OutputStream targetStream, SecretKey secretKey) throws Exception {
        byte[] iv = new byte[IV_LENGTH_BYTES];
        SecureRandom.getInstanceStrong().nextBytes(iv);

        Cipher cipher = Cipher.getInstance(ALGORITHM);
        GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, spec);

        targetStream.write(iv);

        return new CipherOutputStream(targetStream, cipher);
    }

    public CipherInputStream unwrap(InputStream source, SecretKey secretKey) throws Exception {
        byte[] iv = new byte[IV_LENGTH_BYTES];
        int totalRead = 0;
        while (totalRead < IV_LENGTH_BYTES) {
            int read = source.read(iv, totalRead, IV_LENGTH_BYTES - totalRead);
            if (read == -1) {
                throw new IllegalStateException("Stream ended before IV could be fully read");
            }
            totalRead += read;
        }

        Cipher cipher = Cipher.getInstance(ALGORITHM);
        GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv);
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec);

        return new CipherInputStream(source, cipher);
    }

    public static SecretKey generateKeyFromBytes(byte[] rawKey256Bits) {
        return new SecretKeySpec(rawKey256Bits, "AES");
    }
}
