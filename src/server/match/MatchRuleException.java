package server.match;

import network.protocol.ProtocolErrorCode;

/** A client-correctable rule violation inside an authoritative match. */
public final class MatchRuleException extends RuntimeException {
    private final ProtocolErrorCode errorCode;

    public MatchRuleException(ProtocolErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode == null
                ? ProtocolErrorCode.VALIDATION_ERROR : errorCode;
    }

    public ProtocolErrorCode getErrorCode() {
        return errorCode;
    }
}
