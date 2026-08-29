package network.protocol;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

/** Converts validated protocol envelopes to and from one-line JSON. */
public final class ProtocolCodec {
    private final Gson gson;

    public ProtocolCodec() {
        gson = new GsonBuilder().disableHtmlEscaping().create();
    }

    public String encode(NetworkMessage message) {
        if (message == null) {
            throw new ProtocolException(
                    ProtocolErrorCode.INVALID_MESSAGE,
                    "Cannot encode a null message."
            );
        }
        message.validate();
        return gson.toJson(message);
    }

    public NetworkMessage decode(String jsonLine) {
        if (jsonLine == null || jsonLine.isBlank()) {
            throw new ProtocolException(
                    ProtocolErrorCode.MALFORMED_JSON,
                    "Message JSON cannot be blank."
            );
        }
        try {
            NetworkMessage message = gson.fromJson(jsonLine, NetworkMessage.class);
            if (message == null) {
                throw new ProtocolException(
                        ProtocolErrorCode.MALFORMED_JSON,
                        "Message JSON produced no object."
                );
            }
            message.validate();
            return message;
        } catch (ProtocolException exception) {
            throw exception;
        } catch (JsonParseException | IllegalStateException exception) {
            throw new ProtocolException(
                    ProtocolErrorCode.MALFORMED_JSON,
                    "Malformed message JSON.",
                    exception
            );
        }
    }
}
