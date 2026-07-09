package flixstack.inmutavault.controller;

import flixstack.inmutavault.orchestration.BackupOrchestrator;
import flixstack.inmutavault.orchestration.FailureNotifier;
import flixstack.inmutavault.orchestration.RestoreOrchestrator;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
public class BackupController {

    private static final Logger log = LoggerFactory.getLogger(BackupController.class);

    private final BackupOrchestrator backupOrchestrator;
    private final RestoreOrchestrator restoreOrchestrator;
    private final FailureNotifier failureNotifier;

    public BackupController(BackupOrchestrator backupOrchestrator, RestoreOrchestrator restoreOrchestrator,
                            FailureNotifier failureNotifier) {
        this.backupOrchestrator = backupOrchestrator;
        this.restoreOrchestrator = restoreOrchestrator;
        this.failureNotifier = failureNotifier;
    }

    @PostMapping("/backup/run")
    public ResponseEntity<String> triggerBackup() {
        log.info("Backup triggered manually via REST endpoint");
        try {
            BackupOrchestrator.BackupResult result = backupOrchestrator.runBackup();
            return ResponseEntity.ok(
                    "Backup completed successfully.\n" +
                            "Object key: " + result.objectKey() + "\n" +
                            "SHA-256: " + result.sha256Hash()
            );
        } catch (Exception ex) {
            log.error("Backup request failed", ex);
            failureNotifier.notifyBackupFailure("Manual backup via REST endpoint", ex);
            return ResponseEntity.internalServerError()
                    .body("Backup failed: " + ex.getMessage());
        }
    }

    @PostMapping("/backup/restore")
    public ResponseEntity<String> triggerRestore(@RequestParam String objectKey) {
        log.info("Restore triggered manually via REST endpoint for object key: {}", objectKey);
        try {
            restoreOrchestrator.runRestore(objectKey);
            return ResponseEntity.ok("Restore completed successfully for: " + objectKey);
        } catch (Exception ex) {
            log.error("Restore request failed", ex);
            failureNotifier.notifyBackupFailure("Manual restore via REST endpoint for " + objectKey, ex);
            return ResponseEntity.internalServerError().body("Restore failed: " + ex.getMessage());
        }
    }
}