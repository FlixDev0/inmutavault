package flixstack.inmutavault.orchestration;


import flixstack.inmutavault.extraction.MySqlDumpExtractor;
import flixstack.inmutavault.storage.MinioDownloader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that verify the pipeline fails safely and predictably under
 * realistic failure conditions, rather than hanging, corrupting data,
 * or silently succeeding with incomplete results.
 *
 * IMPORTANT: Like BackupRestoreIntegrationTest, these require Docker
 * Compose running (db-origen, minio-storage healthy).
 */
class BackupRestoreErrorHandlingTest {

    /**
     * Simulates the most common real-world operator mistake: attempting to
     * restore an object key that does not exist in MinIO — for example, a
     * typo, a backup that was never actually uploaded, or one that already
     * expired past its retention window. The system must reject this
     * clearly rather than hanging indefinitely or silently doing nothing.
     */
    @Test
    void restoringNonExistentObjectKeyFailsWithClearError() {
        String fakeContainerName = "db-origen";
        String realUser = "app_user";
        String realPassword = "Soria_Db_User_26#";

        String minioEndpoint = "http://localhost:9000";
        String minioAccessKey = "inmutavault-app";
        String minioSecretKey = "InmutaApp_Secure_2026!";
        String minioBucket = "backups-inmutables";

        MinioDownloader downloader = new MinioDownloader(minioEndpoint, minioAccessKey, minioSecretKey, minioBucket);

        // Act & Assert: requesting a key that was never uploaded must throw,
        // not hang or return an empty/corrupt stream.
        Exception thrown = assertThrows(Exception.class, () -> {
            downloader.openDownloadStream("this-backup-does-not-exist-12345.sql.enc");
        });

        assertTrue(
                thrown.getMessage() != null && thrown.getMessage().toLowerCase().contains("key"),
                "Error message should indicate the object key was not found, to help operators diagnose the typo/expiry"
        );
    }

    /**
     * Simulates a misconfiguration scenario: MySQL credentials are wrong
     * (e.g. someone rotated the database password but forgot to update
     * the app's environment variables). The mysqldump process inside the
     * container will reject authentication, and startDumpProcess itself
     * will still succeed (it just starts the docker exec process) — the
     * real failure surfaces as a non-zero exit code, which is what we verify.
     */
    @Test
    void dumpProcessExitsWithErrorWhenMysqlCredentialsAreWrong() throws Exception {
        String containerName = "db-origen";
        String database = "app_origen";
        String wrongUser = "app_user";
        String wrongPassword = "definitely-the-wrong-password-123";

        MySqlDumpExtractor extractor = new MySqlDumpExtractor(containerName, database, wrongUser, wrongPassword);

        Process dumpProcess = extractor.startDumpProcess();

        // Consume stdout fully (even if empty) so the process isn't blocked
        // waiting for its output buffer to be read.
        dumpProcess.getInputStream().readAllBytes();
        int exitCode = dumpProcess.waitFor();

        assertTrue(exitCode != 0,
                "mysqldump must exit with a non-zero code when authentication fails, " +
                        "so the orchestrator can detect and report the failure instead of silently uploading an empty/corrupt backup"
        );
    }
}
