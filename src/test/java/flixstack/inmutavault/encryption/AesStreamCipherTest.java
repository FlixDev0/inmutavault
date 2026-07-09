package flixstack.inmutavault.encryption;

import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class AesStreamCipherTest {

    private final AesStreamCipher cipher = new AesStreamCipher();

    /**
     * Roundtrip test: encrypting plaintext and then decrypting the result
     * must yield back the exact original bytes. This is the fundamental
     * correctness guarantee of the cipher wrapper — if this fails, the
     * entire backup/restore pipeline is broken regardless of anything else.
     */
    @Test
    void encryptingThenDecryptingReturnsOriginalPlaintext() throws Exception {
        // Arrange: generate a random AES-256 key and some sample plaintext
        byte[] rawKey = new byte[32];
        new SecureRandom().nextBytes(rawKey);
        SecretKey secretKey = AesStreamCipher.generateKeyFromBytes(rawKey);

        String originalText = "CREATE TABLE clients (id INT, name VARCHAR(100));";
        byte[] originalBytes = originalText.getBytes();

        // Act: encrypt into an in-memory buffer
        ByteArrayOutputStream encryptedBuffer = new ByteArrayOutputStream();
        try (var encryptStream = cipher.wrap(encryptedBuffer, secretKey)) {
            encryptStream.write(originalBytes);
        }

        // Act: decrypt back from that buffer
        ByteArrayInputStream encryptedInput = new ByteArrayInputStream(encryptedBuffer.toByteArray());
        ByteArrayOutputStream decryptedBuffer = new ByteArrayOutputStream();
        try (var decryptStream = cipher.unwrap(encryptedInput, secretKey)) {
            decryptStream.transferTo(decryptedBuffer);
        }

        // Assert: the decrypted bytes must exactly match the original
        assertArrayEquals(originalBytes, decryptedBuffer.toByteArray());
    }

    /**
     * Confirms that the same plaintext encrypted twice produces different
     * ciphertext each time — because each call generates a fresh random IV.
     * This is a critical security property: reusing IVs with GCM breaks
     * confidentiality guarantees.
     */
    @Test
    void encryptingSamePlaintextTwiceProducesDifferentCiphertext() throws Exception {
        byte[] rawKey = new byte[32];
        new SecureRandom().nextBytes(rawKey);
        SecretKey secretKey = AesStreamCipher.generateKeyFromBytes(rawKey);

        byte[] plaintext = "same content".getBytes();

        ByteArrayOutputStream buffer1 = new ByteArrayOutputStream();
        try (var stream1 = cipher.wrap(buffer1, secretKey)) {
            stream1.write(plaintext);
        }

        ByteArrayOutputStream buffer2 = new ByteArrayOutputStream();
        try (var stream2 = cipher.wrap(buffer2, secretKey)) {
            stream2.write(plaintext);
        }

        org.junit.jupiter.api.Assertions.assertFalse(
                java.util.Arrays.equals(buffer1.toByteArray(), buffer2.toByteArray()),
                "Encrypting identical plaintext twice should yield different ciphertext due to random IVs"
        );
    }
}
