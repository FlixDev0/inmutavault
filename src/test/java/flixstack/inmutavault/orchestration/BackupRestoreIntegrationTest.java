package flixstack.inmutavault.orchestration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration test for the full backup-and-restore cycle.
 *
 * IMPORTANT: This test requires Docker Compose to be running with both
 * MySQL (db-origen) and MinIO (minio-storage) containers healthy, since
 * it exercises the real infrastructure end-to-end rather than mocks.
 * It is intentionally NOT a pure unit test — its purpose is to validate
 * that the entire pipeline (extraction, encryption, upload, download,
 * decryption, restoration) works correctly against real dependencies.
 */
@SpringBootTest
class BackupRestoreIntegrationTest {

    @Autowired
    private BackupOrchestrator backupOrchestrator;

    @Autowired
    private RestoreOrchestrator restoreOrchestrator;

    private static final String TEST_TABLE = "test_integration_marker";

    @Test
    void fullBackupAndRestoreCycleRecoversOriginalData() throws Exception {
        // --- Arrange: create a disposable test table with known content ---
        runMysqlCommand("DROP TABLE IF EXISTS " + TEST_TABLE + ";");
        runMysqlCommand("CREATE TABLE " + TEST_TABLE + " (id INT PRIMARY KEY, marker VARCHAR(50));");
        runMysqlCommand("INSERT INTO " + TEST_TABLE + " VALUES (1, 'integration-test-value');");

        // --- Act: run a real backup ---
        BackupOrchestrator.BackupResult backupResult = backupOrchestrator.runBackup();

        assertNotNull(backupResult.objectKey(), "Backup must produce a valid object key");
        assertNotNull(backupResult.sha256Hash(), "Backup must produce a valid SHA-256 hash");
        assertEquals(64, backupResult.sha256Hash().length(), "SHA-256 hash must be 64 hex characters");

        // --- Act: simulate data loss by dropping the test table ---
        runMysqlCommand("DROP TABLE " + TEST_TABLE + ";");

        // --- Act: restore from the backup just created ---
        restoreOrchestrator.runRestore(backupResult.objectKey());

        // --- Assert: the table and its data must be back exactly as before ---
        String output = runMysqlQueryAndCaptureOutput(
                "SELECT marker FROM " + TEST_TABLE + " WHERE id = 1;"
        );

        assertTrue(output.contains("integration-test-value"),
                "Restored table must contain the original marker value");
    }

    /**
     * Executes a SQL statement inside the db-origen container without
     * capturing output — used for setup/teardown steps (DROP, CREATE, INSERT).
     */
    private void runMysqlCommand(String sql) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "docker", "exec",
                "-e", "MYSQL_PWD=Soria_Db_User_26#",
                "db-origen",
                "mysql", "--user=app_user", "app_origen",
                "-e", sql
        );
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().transferTo(System.out);
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new RuntimeException("Setup/teardown SQL command failed: " + sql);
        }
    }

    /**
     * Executes a SQL query and captures its stdout, so the test can assert
     * on the actual returned data.
     */
    private String runMysqlQueryAndCaptureOutput(String sql) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "docker", "exec",
                "-e", "MYSQL_PWD=Soria_Db_User_26#",
                "db-origen",
                "mysql", "--user=app_user", "app_origen",
                "-e", sql
        );
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes());
        process.waitFor();
        return output;
    }
}
