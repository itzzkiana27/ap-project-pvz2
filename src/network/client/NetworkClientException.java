package network.client;

/** Connection, timeout or protocol failure reported to asynchronous callers. */
public final class NetworkClientException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public NetworkClientException(String message) {
        super(message);
    }

    public NetworkClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
