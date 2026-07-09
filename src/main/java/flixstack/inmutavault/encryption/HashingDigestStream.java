package flixstack.inmutavault.encryption;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class HashingDigestStream {
    private static final String ALGORITHM = "SHA-256";
    /**
     * Wraps a destination OutputStream so that every byte written through it
     * is simultaneously fed into a SHA-256 digest calculation.
     * No extra buffering occurs: hashing happens inline as bytes flow through.
     *
     * @param targetStream the stream that receives the actual bytes (e.g., the S3 upload stream)
     * @return a DigestOutputStream wrapping targetStream, plus access to the digest via getMessageDigest()
     */
    public DigestOutputStream wrap(OutputStream targetStream) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance(ALGORITHM);
        return new DigestOutputStream(targetStream, digest);
    }
    /**
     * Extracts the final SHA-256 hash as a lowercase hex string, once all bytes
     * have been written through the DigestOutputStream.
     * Must be called AFTER the stream is fully written and closed.
     *
     * @param digestStream the stream previously returned by wrap()
     * @return the hex-encoded SHA-256 hash of everything written through the stream
     */
    public String getHexDigest(DigestOutputStream digestStream) {
        byte[] hashBytes = digestStream.getMessageDigest().digest();
        StringBuilder hexBuilder = new StringBuilder();
        for (byte b : hashBytes) {
            hexBuilder.append(String.format("%02x", b));
        }
        return hexBuilder.toString();
    }
}
