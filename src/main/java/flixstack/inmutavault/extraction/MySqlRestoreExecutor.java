package flixstack.inmutavault.extraction;

import java.io.IOException;


public class MySqlRestoreExecutor {
    private final String containerName;
    private final String user;
    private final String password;

    public MySqlRestoreExecutor(String containerName, String user, String password) {
        this.containerName = containerName;
        this.user = user;
        this.password = password;
    }

    /**
     * Starts a `mysql` client process inside the Docker container via `docker exec`,
     * ready to receive SQL statements through its stdin.
     * The caller must write decrypted SQL bytes into the returned process's
     * OutputStream (getOutputStream()) to perform the actual restore.
     */
    public Process startRestoreProcess() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(
                "docker", "exec", "-i",   // -i keeps stdin open for piping
                "-e", "MYSQL_PWD=" + password,
                containerName,
                "mysql",
                "--user=" + user
        );

        builder.redirectErrorStream(false);

        return builder.start();
    }
}
