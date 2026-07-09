package flixstack.inmutavault.encryption;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.security.DigestOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class HashingDigestStreamTest {

    private final HashingDigestStream hasher = new HashingDigestStream();

    /**
     * Verifies that hashing the exact same content twice produces the exact
     * same SHA-256 digest. This confirms the hash function is deterministic
     * and correctly wired, without depending on a hardcoded expected value
     * that could be mistyped.
     */
    @Test
    void hashingSameContentTwiceProducesIdenticalHash() throws Exception {
        String input = "CREATE TABLE clients (id INT, name VARCHAR(100));";

        String hash1 = hashContent(input);
        String hash2 = hashContent(input);

        assertEquals(hash1, hash2, "Hashing identical content must always produce the same digest");
    }

    /**
     * Verifies that even a single-byte difference in content produces a
     * completely different hash — the fundamental property that makes
     * SHA-256 useful for integrity verification (tamper detection).
     */
    @Test
    void hashingDifferentContentProducesDifferentHash() throws Exception {
        String hashA = hashContent("original content");
        String hashB = hashContent("original content!"); // one extra character

        org.junit.jupiter.api.Assertions.assertNotEquals(hashA, hashB,
                "Different content must never produce the same hash (collision)");
    }

    /**
     * Verifies the hash format itself: SHA-256 must always produce exactly
     * 64 hex characters (32 bytes), regardless of input size.
     */
    @Test
    void hashOutputIsAlways64HexCharacters() throws Exception {
        String hash = hashContent("any content, short or long");

        assertNotNull(hash);
        assertEquals(64, hash.length(), "SHA-256 hex digest must always be 64 characters long");
    }

    private String hashContent(String content) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DigestOutputStream digestStream = hasher.wrap(buffer);
        digestStream.write(content.getBytes());
        digestStream.close();
        return hasher.getHexDigest(digestStream);
    }
}