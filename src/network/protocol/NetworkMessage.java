package network.protocol;

import com.google.gson.JsonObject;

import java.util.UUID;

/**
 * One newline-delimited JSON envelope sent between a client and the server.
 * Payload contents are action-specific while the envelope stays stable.
 */
public final class NetworkMessage {
    private int protocolVersion;
    private MessageType type;
    private String requestId;
    private String action;
    private String authToken;
    private Boolean success;
    private String errorCode;
    private String errorMessage;
    private JsonObject payload;

    private NetworkMessage() {
        // Required by Gson.
    }

    public static NetworkMessage request(String action, JsonObject payload) {
        return request(action, payload, null);
    }

    public static NetworkMessage request(
            String action,
            JsonObject payload,
            String authToken
    ) {
        NetworkMessage message = base(MessageType.REQUEST, action, payload);
        message.requestId = UUID.randomUUID().toString();
        message.authToken = blankToNull(authToken);
        return message;
    }

    public static NetworkMessage response(
            NetworkMessage request,
            JsonObject payload
    ) {
        requireRequest(request);
        NetworkMessage message = base(MessageType.RESPONSE, request.action, payload);
        message.requestId = request.requestId;
        message.success = true;
        return message;
    }

    public static NetworkMessage errorResponse(
            NetworkMessage request,
            ProtocolErrorCode code,
            String errorMessage
    ) {
        requireRequest(request);
        return error(
                MessageType.RESPONSE,
                request.requestId,
                request.action,
                code,
                errorMessage
        );
    }

    public static NetworkMessage protocolErrorEvent(
            ProtocolErrorCode code,
            String errorMessage
    ) {
        return error(
                MessageType.EVENT,
                null,
                ProtocolAction.PROTOCOL_ERROR,
                code,
                errorMessage
        );
    }

    public static NetworkMessage event(String action, JsonObject payload) {
        return base(MessageType.EVENT, action, payload);
    }

    private static NetworkMessage base(
            MessageType type,
            String action,
            JsonObject payload
    ) {
        NetworkMessage message = new NetworkMessage();
        message.protocolVersion = ProtocolVersion.CURRENT;
        message.type = type;
        message.action = action;
        message.payload = payload == null ? new JsonObject() : payload.deepCopy();
        return message;
    }

    private static NetworkMessage error(
            MessageType type,
            String requestId,
            String action,
            ProtocolErrorCode code,
            String errorMessage
    ) {
        NetworkMessage message = base(type, action, null);
        message.requestId = requestId;
        message.success = false;
        message.errorCode = code == null
                ? ProtocolErrorCode.INTERNAL_ERROR.name()
                : code.name();
        message.errorMessage = blankToNull(errorMessage);
        return message;
    }

    public void validate() {
        if (protocolVersion != ProtocolVersion.CURRENT) {
            throw new ProtocolException(
                    ProtocolErrorCode.UNSUPPORTED_VERSION,
                    "Unsupported protocol version: " + protocolVersion
            );
        }
        if (type == null) {
            invalid("Message type is required.");
        }
        if (isBlank(action)) {
            invalid("Message action is required.");
        }
        if ((type == MessageType.REQUEST || type == MessageType.RESPONSE)
                && isBlank(requestId)) {
            invalid("Request and response messages require a requestId.");
        }
        if (type == MessageType.RESPONSE && success == null) {
            invalid("Response messages require a success flag.");
        }
        if (type != MessageType.RESPONSE && success != null
                && !ProtocolAction.PROTOCOL_ERROR.equals(action)) {
            invalid("Only responses and protocol-error events use a success flag.");
        }
        if (Boolean.FALSE.equals(success) && isBlank(errorCode)) {
            invalid("Failed messages require an errorCode.");
        }
        if (payload == null) {
            payload = new JsonObject();
        }
    }

    public int getProtocolVersion() {
        return protocolVersion;
    }

    public MessageType getType() {
        return type;
    }

    public String getRequestId() {
        return requestId;
    }

    public String getAction() {
        return action;
    }

    public String getAuthToken() {
        return authToken;
    }

    public Boolean getSuccess() {
        return success;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public JsonObject getPayload() {
        if (payload == null) {
            payload = new JsonObject();
        }
        return payload;
    }

    private static void requireRequest(NetworkMessage request) {
        if (request == null || request.type != MessageType.REQUEST) {
            throw new IllegalArgumentException("A request message is required.");
        }
    }

    private static void invalid(String message) {
        throw new ProtocolException(ProtocolErrorCode.INVALID_MESSAGE, message);
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
