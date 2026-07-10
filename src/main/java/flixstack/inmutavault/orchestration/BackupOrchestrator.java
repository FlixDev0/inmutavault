package flixstack.inmutavault.orchestration;

import flixstack.inmutavault.config.SecretResolver;
import flixstack.inmutavault.encryption.AesStreamCipher;
import flixstack.inmutavault.encryption.HashingDigestStream;
import flixstack.inmutavault.extraction.MySqlDumpExtractor;
import flixstack.inmutavault.storage.MinioUploader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class BackupOrchestrator {
    private final AesStreamCipher cipher = new AesStreamCipher();
    private final HashingDigestStream hasher = new HashingDigestStream();
    private final ExecutorService backupExecutor = Executors.newSingleThreadExecutor();
    private static final Logger log = LoggerFactory.getLogger(BackupOrchestrator.class);
    private static final long BACKUP_TIMEOUT_SECONDS = 60;

    // MySQL source configuration
    @Value("${db.container-name}")
    private String dbContainerName;

    @Value("${db.name}")
    private String dbName;

    @Value("${db.user}")
    private String dbUser;

    @Value("${db.password}")
    private String dbPassword;

    // MinIO destination configuration
    @Value("${minio.endpoint}")
    private String minioEndpoint;

    @Value("${minio.access-key}")
    private String minioAccessKey;

    @Value("${minio.secret-key}")
    private String minioSecretKey;

    @Value("${minio.bucket}")
    private String minioBucket;

    private final SecretResolver secretResolver;

    public BackupOrchestrator(SecretResolver secretResolver) {
        this.secretResolver = secretResolver;
    }
    /**
     * Public entry point. Wraps the actual backup logic with a hard timeout,
     * so that any hang in the pipeline (network issues, DNS resolution
     * problems, pipe deadlocks) never blocks the caller indefinitely.
     */
    public BackupResult runBackup() throws Exception {
        Future<BackupResult> future = backupExecutor.submit(this::runBackupInternal);

        try {
            return future.get(BACKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException te) {
            future.cancel(true); // attempt to interrupt the stuck thread
            log.error("Backup operation timed out after {} seconds — aborting", BACKUP_TIMEOUT_SECONDS);
            throw new RuntimeException("Backup timed out after " + BACKUP_TIMEOUT_SECONDS + " seconds", te);
        } catch (ExecutionException ee) {
            Throwable cause = ee.getCause();
            if (cause instanceof Exception realException) {
                throw realException;
            }
            throw ee;
        }
    }

    /**
     * Runs one full backup cycle: extract from MySQL, encrypt, hash,
     * and upload to MinIO — all as a single continuous stream, without
     * ever holding the full dump in memory.
     *
     * @return a BackupResult containing the final object key and its SHA-256 hash
     */
    private BackupResult runBackupInternal() throws Exception {

        String objectKey = buildObjectKey();
        log.info("Starting backup process. Target object key: {}", objectKey);

        SecretKey secretKey = AesStreamCipher.generateKeyFromBytes(Base64.getDecoder()
                .decode(secretResolver.resolveAesKeyBase64()));
        MySqlDumpExtractor extractor = new MySqlDumpExtractor(dbContainerName, dbName, dbUser, dbPassword);
        MinioUploader uploader = new MinioUploader(minioEndpoint, minioAccessKey, minioSecretKey, minioBucket);

        CountDownLatch uploadFinished = new CountDownLatch(1);
        Exception[] uploadError = new Exception[1];
        DigestOutputStream[] hashedStreamHolder = new DigestOutputStream[1];

        Process dumpProcess = extractor.startDumpProcess();

        try {
            // --- Build the stream pipeline: MinIO <- Hash <- Cipher <- mysqldump ---
            OutputStream s3Stream = uploader.openUploadStream(objectKey);
            DigestOutputStream hashedStream = hasher.wrap(s3Stream);
            CipherOutputStream encryptedStream = cipher.wrap(hashedStream, secretKey);
            hashedStreamHolder[0] = hashedStream;

            Thread pumpThread = new Thread(() -> {
                try (encryptedStream) {
                    dumpProcess.getInputStream().transferTo(encryptedStream);
                } catch (IOException ex) {
                    uploadError[0] = ex;
                } finally {
                    uploadFinished.countDown();
                }
            }, "backup-pump-thread");

            pumpThread.start();

            int exitCode;
            try {
                exitCode = dumpProcess.waitFor();
                uploadFinished.await();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw ie;
            }

            if (exitCode != 0) {
                log.error("mysqldump exited with non-zero exit code {} for object key: {}", exitCode, objectKey);
                throw new RuntimeException("mysqldump exited with non-zero exit code " + exitCode);
            }
            if (uploadError[0] != null) {
                log.error("Upload pipeline failed for object key: {}", objectKey, uploadError[0]);
                throw uploadError[0];
            }

            String finalHash = hasher.getHexDigest(hashedStreamHolder[0]);
            try (OutputStream hashStream = uploader.openUploadStream(objectKey + ".sha256")) {
                hashStream.write(finalHash.getBytes());
            }
            log.info("Uploaded integrity companion file for: {}", objectKey);

            log.info("Backup completed successfully. Object: {}, SHA-256: {}", objectKey, finalHash);
            return new BackupResult(objectKey, finalHash);

        } finally {
            uploader.shutdown();
            if (dumpProcess.isAlive()) {
                log.warn("Forcibly terminating mysqldump process for object key: {}", objectKey);
                dumpProcess.destroyForcibly();
            }
        }
    }

    private String buildObjectKey() {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        return "backup-" + dbName + "-" + timestamp + ".sql.enc";
    }

    public record BackupResult(String objectKey, String sha256Hash) {
    }
}