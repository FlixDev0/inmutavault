package flixstack.inmutavault.orchestration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

/**
 * Sends failure notifications to a Discord channel via webhook, so that
 * scheduled backup failures don't go unnoticed in log files nobody is
 * actively watching. This is a best-effort notification: if the webhook
 * call itself fails (e.g. Discord is down, network issue), we log that
 * failure but never let it interrupt or mask the original backup error.
 */
@Component
public class FailureNotifier {

    private static final Logger log = LoggerFactory.getLogger(FailureNotifier.class);

    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${discord.webhook-url}")
    private String discordWebhookUrl;

    public void notifyBackupFailure(String context, Exception ex) {
        String message = String.format(
                "🚨 **InmutaVault Backup Failure**\n**Context:** %s\n**Error:** %s",
                context,
                ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()
        );
        sendDiscordMessage(message);
    }

    private void sendDiscordMessage(String content) {
        if (discordWebhookUrl == null || discordWebhookUrl.isBlank()) {
            log.warn("Discord webhook URL not configured — skipping failure notification");
            return;
        }

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            Map<String, String> payload = Map.of("content", content);
            HttpEntity<Map<String, String>> request = new HttpEntity<>(payload, headers);

            restTemplate.postForEntity(discordWebhookUrl, request, String.class);
            log.info("Discord failure notification sent successfully");

        } catch (Exception notificationEx) {
            // Critical: never let a failed notification attempt mask or
            // interrupt handling of the original backup failure.
            log.error("Failed to send Discord notification", notificationEx);
        }
    }
}