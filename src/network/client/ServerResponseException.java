package network.client;

/** A valid response in which the server rejected the requested operation. */
public final class ServerResponseException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String errorCode;

    public ServerResponseException(String errorCode, String message) {
        super(message == null || message.isBlank() ? "Server rejected the request." : message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
