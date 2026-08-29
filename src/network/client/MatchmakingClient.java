package network.client;

import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolErrorCode;
import network.protocol.matchmaking.MatchAssignment;
import network.protocol.matchmaking.MatchInvite;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Typed asynchronous client API for I, Zombie opponent selection. */
public final class MatchmakingClient {
    private final GameClient client;
    private final AccountClient accounts;

    public MatchmakingClient(GameClient client) {
        this(client, null);
    }

    public MatchmakingClient(GameClient client, AccountClient accounts) {
        if (client == null) {
            throw new IllegalArgumentException("Game client is required.");
        }
        this.client = client;
        this.accounts = accounts;
    }

    public CompletableFuture<String> invite(String targetUsername) {
        return invite(targetUsername, 1);
    }

    public CompletableFuture<String> invite(String targetUsername, int levelNumber) {
        JsonObject payload = new JsonObject();
        payload.addProperty("targetUsername", targetUsername);
        payload.addProperty("levelNumber", levelNumber);
        return request(ProtocolAction.INVITE_PLAYER, payload)
                .thenApply(response -> response.getPayload().get("inviteId").getAsString());
    }

    public CompletableFuture<Optional<MatchAssignment>> respond(
            String inviteId,
            boolean accepted
    ) {
        JsonObject payload = new JsonObject();
        payload.addProperty("inviteId", inviteId);
        payload.addProperty("accepted", accepted);
        return request(ProtocolAction.RESPOND_TO_INVITE, payload)
                .thenApply(this::optionalAssignment);
    }

    public CompletableFuture<Void> cancelInvite(String inviteId) {
        JsonObject payload = new JsonObject();
        payload.addProperty("inviteId", inviteId);
        return request(ProtocolAction.CANCEL_INVITE, payload)
                .thenApply(ignored -> null);
    }

    public CompletableFuture<Optional<MatchAssignment>> joinRandomQueue() {
        return joinRandomQueue(1);
    }

    public CompletableFuture<Optional<MatchAssignment>> joinRandomQueue(int levelNumber) {
        JsonObject payload = new JsonObject();
        payload.addProperty("levelNumber", levelNumber);
        return request(ProtocolAction.JOIN_RANDOM_QUEUE, payload)
                .thenApply(this::optionalAssignment);
    }

    public CompletableFuture<Void> leaveRandomQueue() {
        return request(ProtocolAction.LEAVE_RANDOM_QUEUE, new JsonObject())
                .thenApply(ignored -> null);
    }

    public NetworkEventListener onInvite(Consumer<MatchInvite> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                MatchInvite.fromJson(event.getPayload()));
        client.addEventListener(ProtocolAction.MATCH_INVITE_RECEIVED, wrapper);
        return wrapper;
    }

    public NetworkEventListener onMatchFound(Consumer<MatchAssignment> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                MatchAssignment.fromJson(event.getPayload()));
        client.addEventListener(ProtocolAction.MATCH_FOUND, wrapper);
        return wrapper;
    }

    public NetworkEventListener onInviteDeclined(Consumer<String> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                event.getPayload().get("byUsername").getAsString());
        client.addEventListener(ProtocolAction.MATCH_INVITE_DECLINED, wrapper);
        return wrapper;
    }

    public NetworkEventListener onCancelled(Consumer<String> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                event.getPayload().get("reason").getAsString());
        client.addEventListener(ProtocolAction.MATCHMAKING_CANCELLED, wrapper);
        return wrapper;
    }

    private CompletableFuture<NetworkMessage> request(String action, JsonObject payload) {
        return client.connectAsync()
                .thenCompose(ignored -> ensureSession())
                .thenCompose(ignored -> client.request(action, payload))
                .thenCompose(response -> retryAfterExpiredSession(
                        action, payload, response))
                .thenApply(this::requireSuccess);
    }

    private CompletableFuture<Void> ensureSession() {
        if (client.getAuthToken() != null) {
            return CompletableFuture.completedFuture(null);
        }
        if (accounts == null) {
            return CompletableFuture.completedFuture(null);
        }
        return accounts.restoreSession();
    }

    private CompletableFuture<NetworkMessage> retryAfterExpiredSession(
            String action,
            JsonObject payload,
            NetworkMessage response
    ) {
        if (Boolean.FALSE.equals(response.getSuccess())
                && ProtocolErrorCode.NOT_AUTHENTICATED.name()
                .equals(response.getErrorCode())
                && accounts != null) {
            client.setAuthToken(null);
            return accounts.restoreSession()
                    .thenCompose(ignored -> client.request(action, payload));
        }
        return CompletableFuture.completedFuture(response);
    }

    private NetworkMessage requireSuccess(NetworkMessage response) {
        if (!Boolean.TRUE.equals(response.getSuccess())) {
            throw new ServerResponseException(
                    response.getErrorCode(), response.getErrorMessage());
        }
        return response;
    }

    private Optional<MatchAssignment> optionalAssignment(NetworkMessage response) {
        if (!response.getPayload().has("assignment")) {
            return Optional.empty();
        }
        return Optional.of(MatchAssignment.fromJson(
                response.getPayload().getAsJsonObject("assignment")));
    }
}
