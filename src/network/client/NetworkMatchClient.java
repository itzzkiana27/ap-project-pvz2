package network.client;

import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolErrorCode;
import network.protocol.match.MatchReaction;
import network.protocol.match.MatchSnapshot;
import network.protocol.match.ReactionType;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Typed asynchronous client API for one authoritative I, Zombie duel. */
public final class NetworkMatchClient {
    private final GameClient client;
    private final AccountClient accounts;

    public NetworkMatchClient(GameClient client, AccountClient accounts) {
        if (client == null || accounts == null) {
            throw new IllegalArgumentException("Network transport and account client are required.");
        }
        this.client = client;
        this.accounts = accounts;
    }

    public CompletableFuture<MatchSnapshot> join(String matchId) {
        return request(ProtocolAction.JOIN_MATCH, matchPayload(matchId))
                .thenApply(response -> MatchSnapshot.fromJson(response.getPayload()));
    }

    public CompletableFuture<MatchSnapshot> state(String matchId) {
        return request(ProtocolAction.GET_MATCH_STATE, matchPayload(matchId))
                .thenApply(response -> MatchSnapshot.fromJson(response.getPayload()));
    }

    public CompletableFuture<MatchSnapshot> placePlant(
            String matchId, String plantType, int column, int row
    ) {
        return submit(matchId, "PLACE_PLANT", plantType, column, row);
    }

    public CompletableFuture<MatchSnapshot> placeZombie(
            String matchId, String zombieType, int column, int row
    ) {
        return submit(matchId, "PLACE_ZOMBIE", zombieType, column, row);
    }

    public CompletableFuture<MatchSnapshot> shovelPlant(
            String matchId, int column, int row
    ) {
        return submit(matchId, "SHOVEL_PLANT", "", column, row);
    }

    public CompletableFuture<MatchSnapshot> usePlantFood(
            String matchId, int column, int row
    ) {
        return submit(matchId, "USE_PLANT_FOOD", "", column, row);
    }

    public CompletableFuture<MatchSnapshot> leave(String matchId) {
        return request(ProtocolAction.LEAVE_MATCH, matchPayload(matchId))
                .thenApply(response -> MatchSnapshot.fromJson(response.getPayload()));
    }

    public CompletableFuture<MatchReaction> sendReaction(
            String matchId,
            ReactionType reaction
    ) {
        if (reaction == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Reaction is required."));
        }
        JsonObject payload = matchPayload(matchId);
        payload.addProperty("reactionId", reaction.name());
        return request(ProtocolAction.SEND_REACTION, payload)
                .thenApply(response -> MatchReaction.fromJson(response.getPayload()));
    }

    public NetworkEventListener onState(Consumer<MatchSnapshot> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                MatchSnapshot.fromJson(event.getPayload()));
        client.addEventListener(ProtocolAction.MATCH_STATE, wrapper);
        return wrapper;
    }

    public NetworkEventListener onEnded(Consumer<MatchSnapshot> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                MatchSnapshot.fromJson(event.getPayload()));
        client.addEventListener(ProtocolAction.MATCH_ENDED, wrapper);
        return wrapper;
    }

    public NetworkEventListener onReaction(Consumer<MatchReaction> listener) {
        NetworkEventListener wrapper = event -> listener.accept(
                MatchReaction.fromJson(event.getPayload()));
        client.addEventListener(ProtocolAction.MATCH_REACTION, wrapper);
        return wrapper;
    }

    public void removeStateListener(NetworkEventListener listener) {
        client.removeEventListener(ProtocolAction.MATCH_STATE, listener);
    }

    public void removeEndedListener(NetworkEventListener listener) {
        client.removeEventListener(ProtocolAction.MATCH_ENDED, listener);
    }

    public void removeReactionListener(NetworkEventListener listener) {
        client.removeEventListener(ProtocolAction.MATCH_REACTION, listener);
    }

    private CompletableFuture<MatchSnapshot> submit(
            String matchId,
            String matchAction,
            String unitType,
            int column,
            int row
    ) {
        JsonObject payload = matchPayload(matchId);
        payload.addProperty("matchAction", matchAction);
        payload.addProperty("unitType", unitType);
        payload.addProperty("column", column);
        payload.addProperty("row", row);
        return request(ProtocolAction.SUBMIT_MATCH_ACTION, payload)
                .thenApply(response -> MatchSnapshot.fromJson(response.getPayload()));
    }

    private CompletableFuture<NetworkMessage> request(String action, JsonObject payload) {
        return client.connectAsync()
                .thenCompose(ignored -> ensureSession())
                .thenCompose(ignored -> client.request(action, payload))
                .thenCompose(response -> retryAfterExpiredSession(action, payload, response))
                .thenApply(this::requireSuccess);
    }

    private CompletableFuture<Void> ensureSession() {
        if (client.getAuthToken() != null) {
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
                && ProtocolErrorCode.NOT_AUTHENTICATED.name().equals(response.getErrorCode())) {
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

    private static JsonObject matchPayload(String matchId) {
        JsonObject payload = new JsonObject();
        payload.addProperty("matchId", matchId);
        return payload;
    }
}
