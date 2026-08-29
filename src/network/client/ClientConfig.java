package network.client;

/** Immutable connection settings, overridable with JVM system properties. */
public final class ClientConfig {
    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 54555;
    public static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 3_000;
    public static final int DEFAULT_REQUEST_TIMEOUT_MILLIS = 5_000;

    private final String host;
    private final int port;
    private final int connectTimeoutMillis;
    private final int requestTimeoutMillis;
    private final String clientName;

    public ClientConfig(
            String host,
            int port,
            int connectTimeoutMillis,
            int requestTimeoutMillis,
            String clientName
    ) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Server host is required.");
        }
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("Server port must be between 1 and 65535.");
        }
        if (connectTimeoutMillis < 1 || requestTimeoutMillis < 1) {
            throw new IllegalArgumentException("Network timeouts must be positive.");
        }
        this.host = host;
        this.port = port;
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.requestTimeoutMillis = requestTimeoutMillis;
        this.clientName = clientName == null || clientName.isBlank()
                ? "PVZ2-client" : clientName.trim();
    }

    public static ClientConfig defaults() {
        String host = System.getProperty("pvz.server.host", DEFAULT_HOST);
        int port = integerProperty("pvz.server.port", DEFAULT_PORT);
        int connectTimeout = integerProperty(
                "pvz.server.connectTimeoutMillis",
                DEFAULT_CONNECT_TIMEOUT_MILLIS
        );
        int requestTimeout = integerProperty(
                "pvz.server.requestTimeoutMillis",
                DEFAULT_REQUEST_TIMEOUT_MILLIS
        );
        return new ClientConfig(
                host,
                port,
                connectTimeout,
                requestTimeout,
                "PVZ2-LibGDX"
        );
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public int getConnectTimeoutMillis() {
        return connectTimeoutMillis;
    }

    public int getRequestTimeoutMillis() {
        return requestTimeoutMillis;
    }

    public String getClientName() {
        return clientName;
    }

    private static int integerProperty(String name, int fallback) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "System property " + name + " must be a number.",
                    exception
            );
        }
    }
}
