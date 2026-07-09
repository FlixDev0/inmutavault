package flixstack.inmutavault.orchestration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ScheduledBackupRunner {

    private static final Logger log = LoggerFactory.getLogger(ScheduledBackupRunner.class);

    private final BackupOrchestrator backupOrchestrator;
    private final FailureNotifier failureNotifier;

    public ScheduledBackupRunner(BackupOrchestrator backupOrchestrator, FailureNotifier failureNotifier) {
        this.backupOrchestrator = backupOrchestrator;
        this.failureNotifier = failureNotifier;
    }

    @Scheduled(cron = "0 0 2 * * *")
    public void runScheduledBackup() {
        log.info("Scheduled backup triggered automatically");
        try {
            BackupOrchestrator.BackupResult result = backupOrchestrator.runBackup();
            log.info("Scheduled backup completed. Object key: {}, SHA-256: {}",
                    result.objectKey(), result.sha256Hash());
        } catch (Exception ex) {
            log.error("Scheduled backup failed", ex);
            failureNotifier.notifyBackupFailure("Scheduled automatic backup", ex);
        }
    }
}
