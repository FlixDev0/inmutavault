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

    private static final int MAX_ATTEMPTS = 3;
    private static final long BASE_BACKOFF_MILLIS = 5000;

    public ScheduledBackupRunner(BackupOrchestrator backupOrchestrator, FailureNotifier failureNotifier) {
        this.backupOrchestrator = backupOrchestrator;
        this.failureNotifier = failureNotifier;
    }

    @Scheduled(cron = "0 0 2 * * *")
    public void runScheduledBackup() {
        log.info("Scheduled backup triggered automatically");
        Exception lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                BackupOrchestrator.BackupResult result = backupOrchestrator.runBackup();
                log.info("Scheduled backup completed on attempt {}/{}. Object key: {}, SHA-256: {}",
                        attempt, MAX_ATTEMPTS, result.objectKey(), result.sha256Hash());
                return; // success stop retrying
            } catch (Exception ex) {
                lastError = ex;
                log.warn("Backup attempt {}/{} failed: {}", attempt, MAX_ATTEMPTS, ex.getMessage());

                if (attempt < MAX_ATTEMPTS) {
                    long backoffMillis = BASE_BACKOFF_MILLIS * (long) Math.pow(3, attempt - 1);
                    log.info("Retrying in {} ms...", backoffMillis);
                    try {
                        Thread.sleep(backoffMillis);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break; // don't retry if we were interrupted
                    }
                }
            }
        }
        // All attempts exhausted — this is now a real, actionable failure.
        log.error("Scheduled backup failed after {} attempts", MAX_ATTEMPTS, lastError);
        failureNotifier.notifyBackupFailure(
                "Scheduled automatic backup (failed after " + MAX_ATTEMPTS + " attempts)",
                lastError
        );
    }
}