package server;

import java.nio.file.Path;

/** Immutable startup settings for the multiplayer server. */
public final class ServerConfig {
    public static final String DEFAULT_HOST = "0.0.0.0";
    public static final int DEFAULT_PORT = 54555;
    public static final int DEFAULT_MAX_CLIENTS = 64;
    public static final Path DEFAULT_ACCOUNT_FILE =
            Path.of("data", "server-accounts.json");

    private final String host;
    private final int port;
    private final int maxClients;
    private final Path accountFile;

    public ServerConfig(String host, int port, int maxClients) {
        this(host, port, maxClients, DEFAULT_ACCOUNT_FILE);
    }

    public ServerConfig(String host, int port, int maxClients, Path accountFile) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Server host is required.");
        }
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("Server port must be between 0 and 65535.");
        }
        if (maxClients < 1) {
            throw new IllegalArgumentException("Server maxClients must be positive.");
        }
        if (accountFile == null) {
            throw new IllegalArgumentException("Server account file is required.");
        }
        this.host = host;
        this.port = port;
        this.maxClients = maxClients;
        this.accountFile = accountFile;
    }

    public static ServerConfig defaults() {
        return new ServerConfig(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_MAX_CLIENTS);
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public int getMaxClients() {
        return maxClients;
    }

    public Path getAccountFile() {
        return accountFile;
    }
}
