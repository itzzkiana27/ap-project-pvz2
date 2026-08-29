package network.protocol;

/** Signals invalid input at the network boundary without leaking implementation details. */
public final class ProtocolException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final ProtocolErrorCode errorCode;

    public ProtocolException(ProtocolErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ProtocolException(
            ProtocolErrorCode errorCode,
            String message,
            Throwable cause
    ) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ProtocolErrorCode getErrorCode() {
        return errorCode;
    }
}
