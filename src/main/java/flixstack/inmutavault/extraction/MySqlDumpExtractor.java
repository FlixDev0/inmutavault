package flixstack.inmutavault.extraction;

import java.io.IOException;

public class MySqlDumpExtractor {

    private final String containerName;
    private final String database;
    private final String user;
    private final String password;

    /**
     * @param containerName the name of the running Docker container hosting MySQL
     *                       (e.g. "db-origen"), as defined in docker-compose.yml
     */
    public MySqlDumpExtractor(String containerName, String database, String user, String password) {
        this.containerName = containerName;
        this.database = database;
        this.user = user;
        this.password = password;
    }

    /**
     * Executes mysqldump INSIDE the MySQL Docker container via `docker exec`,
     * and returns the running process so its stdout can be consumed as a stream.
     * This avoids requiring mysqldump to be installed on the host machine —
     * the app only needs access to the Docker daemon, matching how it would
     * run in a fully containerized production environment.
     */
    public Process startDumpProcess() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(
                "docker", "exec",
                "-e", "MYSQL_PWD=" + password,   // env var scoped to the exec'd process only
                containerName,
                "mysqldump",
                "--single-transaction",
                "--user=" + user,
                "--databases", database
        );

        builder.redirectErrorStream(false);

        return builder.start();
    }
}