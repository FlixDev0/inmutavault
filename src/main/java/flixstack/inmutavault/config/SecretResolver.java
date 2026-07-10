package flixstack.inmutavault.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Resolves the AES encryption key from a Docker Secret file when available,
 * falling back to an environment variable otherwise. Docker Secrets are
 * preferred because they are mounted as files with restricted permissions
 * inside the container's filesystem, and never appear in `docker inspect`
 * output or process environment listings — unlike environment variables,
 * which are visible to anyone with access to inspect the running container.
 */
@Component
public class SecretResolver {

    @Value("${backup.aes-key-file:#{null}}")
    private String aesKeyFilePath;

    @Value("${backup.aes-key-base64:#{null}}")
    private String aesKeyEnvFallback;

    public String resolveAesKeyBase64() throws IOException {
        if (aesKeyFilePath != null && Files.exists(Path.of(aesKeyFilePath))) {
            return Files.readString(Path.of(aesKeyFilePath)).trim();
        }
        if (aesKeyEnvFallback != null) {
            return aesKeyEnvFallback;
        }
        throw new IllegalStateException("No AES key source configured (neither Docker Secret file nor env var found)");
    }
}
