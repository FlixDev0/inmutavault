package flixstack.inmutavault.orchestration;

import flixstack.inmutavault.config.SecretResolver;
import flixstack.inmutavault.encryption.AesStreamCipher;
import flixstack.inmutavault.extraction.MySqlRestoreExecutor;
import flixstack.inmutavault.storage.MinioDownloader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import javax.crypto.CipherInputStream;
import javax.crypto.SecretKey;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

@Component
public class RestoreOrchestrator {
    private static final Logger log = LoggerFactory.getLogger(RestoreOrchestrator.class);

    private final AesStreamCipher cipher = new AesStreamCipher();

    @Value("${db.container-name}")
    private String dbContainerName;

    @Value("${db.user}")
    private String dbUser;

    @Value("${db.password}")
    private String dbPassword;

    @Value("${minio.endpoint}")
    private String minioEndpoint;

    @Value("${minio.access-key}")
    private String minioAccessKey;

    @Value("${minio.secret-key}")
    private String minioSecretKey;

    @Value("${minio.bucket}")
    private String minioBucket;

    private final SecretResolver secretResolver;

    public RestoreOrchestrator(SecretResolver secretResolver) {
        this.secretResolver = secretResolver;
    }

    public void runRestore(String objectKey) throws Exception {
        log.info("Starting restore process for object key: {}", objectKey);

        SecretKey secretKey = AesStreamCipher.generateKeyFromBytes(Base64.getDecoder()
                .decode(secretResolver.resolveAesKeyBase64()));
        MinioDownloader downloader = new MinioDownloader(minioEndpoint, minioAccessKey, minioSecretKey, minioBucket);

        // --- Step 1: download the FULL ciphertext into memory/temp buffer,
        // and verify its SHA-256 hash BEFORE touching the database at all.
        // This is a deliberate trade-off: restore is a rare, safety-critical
        // operation, so verifying integrity fully before writing anything to
        // MySQL takes priority over pure streaming (which we keep for backup,
        // the frequent hot path where memory footprint matters more).
        byte[] ciphertext = downloadFullCiphertext(objectKey, downloader);
        String expectedHash = downloadExpectedHash(objectKey, downloader);
        String actualHash = computeSha256Hex(ciphertext);

        if (!actualHash.equalsIgnoreCase(expectedHash)) {
            log.error("Integrity check FAILED for object key: {}. Expected: {}, Actual: {}",
                    objectKey, expectedHash, actualHash);
            throw new SecurityException(
                    "Backup integrity verification failed for " + objectKey +
                            " — the stored object does not match its recorded SHA-256 hash. " +
                            "Restore aborted to prevent applying corrupted or tampered data."
            );
        }
        log.info("Integrity check passed for object key: {}. SHA-256 verified.", objectKey);

        // --- Step 2: only now, with integrity confirmed, decrypt and restore ---
        MySqlRestoreExecutor restoreExecutor = new MySqlRestoreExecutor(dbContainerName, dbUser, dbPassword);
        Process restoreProcess = restoreExecutor.startRestoreProcess();

        try (var ciphertextStream = new java.io.ByteArrayInputStream(ciphertext)) {

            CipherInputStream decryptedStream = cipher.unwrap(ciphertextStream, secretKey);
            OutputStream mysqlStdin = restoreProcess.getOutputStream();

            try (mysqlStdin) {
                decryptedStream.transferTo(mysqlStdin);
            }

            int exitCode;
            try {
                exitCode = restoreProcess.waitFor();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw ie;
            }

            if (exitCode != 0) {
                log.error("mysql restore process exited with non-zero code: {} for object key: {}", exitCode, objectKey);
                throw new RuntimeException("mysql restore process exited with non-zero code: " + exitCode);
            }

            log.info("Restore completed successfully for object key: {}", objectKey);

        } catch (Exception ex) {
            log.error("Restore failed for object key: {}", objectKey, ex);
            throw ex;
        } finally {
            if (restoreProcess.isAlive()) {
                restoreProcess.destroyForcibly();
            }
        }
    }

    /**
     * Downloads the entire encrypted object into memory as a byte array.
     * This is an intentional exception to the streaming principle used
     * elsewhere in the system — see the design note in runRestore().
     * Acceptable here because backups are expected to be modest in size
     * for this thesis's scope; a production system handling multi-GB
     * backups would instead verify the hash against a temp file on disk.
     */
    private byte[] downloadFullCiphertext(String objectKey, MinioDownloader downloader) throws Exception {
        try (ResponseInputStream<GetObjectResponse> download = downloader.openDownloadStream(objectKey)) {
            return download.readAllBytes();
        }
    }

    private String downloadExpectedHash(String objectKey, MinioDownloader downloader) throws Exception {
        String hashObjectKey = objectKey + ".sha256";
        try (ResponseInputStream<GetObjectResponse> hashDownload = downloader.openDownloadStream(hashObjectKey)) {
            return new String(hashDownload.readAllBytes()).trim();
        }
    }

    private String computeSha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashBytes = digest.digest(data);
        return HexFormat.of().formatHex(hashBytes);
    }
}
