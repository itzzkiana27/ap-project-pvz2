package network.protocol;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProtocolCodecTest {
    private final ProtocolCodec codec = new ProtocolCodec();

    @Test
    void requestRoundTripPreservesEnvelopeAndPayload() {
        JsonObject payload = new JsonObject();
        payload.addProperty("clientName", "Amirreza's MacBook");
        payload.addProperty("message", "سلام");

        NetworkMessage original = NetworkMessage.request(
                ProtocolAction.HELLO, payload, "session-token");
        NetworkMessage decoded = codec.decode(codec.encode(original));

        assertEquals(ProtocolVersion.CURRENT, decoded.getProtocolVersion());
        assertEquals(MessageType.REQUEST, decoded.getType());
        assertEquals(original.getRequestId(), decoded.getRequestId());
        assertEquals(ProtocolAction.HELLO, decoded.getAction());
        assertEquals("session-token", decoded.getAuthToken());
        assertEquals("سلام", decoded.getPayload().get("message").getAsString());
        assertFalse(codec.encode(original).contains("\n"));
    }

    @Test
    void malformedJsonGetsStableErrorCode() {
        ProtocolException exception = assertThrows(
                ProtocolException.class,
                () -> codec.decode("{ definitely-not-json }")
        );

        assertEquals(ProtocolErrorCode.MALFORMED_JSON, exception.getErrorCode());
    }

    @Test
    void unsupportedProtocolVersionIsRejected() {
        String json = "{\"protocolVersion\":999,\"type\":\"EVENT\","
                + "\"action\":\"PING\",\"payload\":{}}";

        ProtocolException exception = assertThrows(
                ProtocolException.class,
                () -> codec.decode(json)
        );

        assertEquals(ProtocolErrorCode.UNSUPPORTED_VERSION, exception.getErrorCode());
        assertTrue(exception.getMessage().contains("999"));
    }
}
