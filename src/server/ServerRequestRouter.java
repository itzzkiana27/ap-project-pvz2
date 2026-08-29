package server;

import com.google.gson.JsonObject;
import network.protocol.MessageType;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolErrorCode;
import network.protocol.ProtocolVersion;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Routes request actions without coupling transport code to game services. */
public final class ServerRequestRouter {
    private static final String SERVER_NAME = "PVZ2 Phase 3 Server";

    private final Map<String, ServerRequestHandler> handlers =
            new ConcurrentHashMap<>();
    private final ConnectionRegistry connections;
    private final Clock clock;

    public ServerRequestRouter(ConnectionRegistry connections, Clock clock) {
        if (connections == null || clock == null) {
            throw new IllegalArgumentException("Connections and clock are required.");
        }
        this.connections = connections;
        this.clock = clock;
        registerBuiltInHandlers();
    }

    public void register(String action, ServerRequestHandler handler) {
        if (action == null || action.isBlank() || handler == null) {
            throw new IllegalArgumentException("Action and handler are required.");
        }
        handlers.put(action, handler);
    }

    public NetworkMessage route(ClientSession client, NetworkMessage request) {
        if (request.getType() != MessageType.REQUEST) {
            return NetworkMessage.protocolErrorEvent(
                    ProtocolErrorCode.INVALID_MESSAGE,
                    "The server accepts request messages from clients."
            );
        }
        if (!client.isHandshakeComplete()
                && !ProtocolAction.HELLO.equals(request.getAction())) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.INVALID_MESSAGE,
                    "Send HELLO before other requests."
            );
        }
        ServerRequestHandler handler = handlers.get(request.getAction());
        if (handler == null) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.UNSUPPORTED_ACTION,
                    "Unsupported action: " + request.getAction()
            );
        }
        return handler.handle(client, request);
    }

    private void registerBuiltInHandlers() {
        register(ProtocolAction.HELLO, this::hello);
        register(ProtocolAction.PING, this::ping);
    }

    private NetworkMessage hello(ClientSession client, NetworkMessage request) {
        if (client.isHandshakeComplete()) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.INVALID_MESSAGE,
                    "HELLO has already completed for this connection."
            );
        }
        JsonObject requestPayload = request.getPayload();
        if (requestPayload.has("clientName")) {
            client.setClientName(requestPayload.get("clientName").getAsString());
        }
        client.completeHandshake();

        JsonObject payload = new JsonObject();
        payload.addProperty("serverName", SERVER_NAME);
        payload.addProperty("protocolVersion", ProtocolVersion.CURRENT);
        payload.addProperty("connectionId", client.getConnectionId());
        payload.addProperty("connectedClients", connections.size());
        payload.addProperty("serverTimeEpochMillis", clock.millis());
        return NetworkMessage.response(request, payload);
    }

    private NetworkMessage ping(ClientSession client, NetworkMessage request) {
        JsonObject payload = new JsonObject();
        payload.addProperty("connectionId", client.getConnectionId());
        payload.addProperty("serverTimeEpochMillis", clock.millis());
        return NetworkMessage.response(request, payload);
    }
}
