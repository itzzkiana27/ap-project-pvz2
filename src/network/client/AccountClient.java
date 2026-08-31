package network.client;

import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.account.AccountProfile;

import java.util.concurrent.CompletableFuture;
import java.util.ArrayList;
import java.util.List;

/** Typed asynchronous account operations built on the shared game connection. */
public final class AccountClient {
    private final GameClient client;
    private volatile String lastUsername;
    private volatile String lastPasswordHash;

    public AccountClient(GameClient client) {
        if (client == null) {
            throw new IllegalArgumentException("Game client is required.");
        }
        this.client = client;
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    public CompletableFuture<String> register(
            String username,
            String passwordHash,
            String nickname,
            String email,
            String gender,
            String securityQuestion,
            String securityAnswerHash
    ) {
        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        payload.addProperty("passwordHash", passwordHash);
        payload.addProperty("nickname", nickname);
        payload.addProperty("email", email);
        payload.addProperty("gender", gender);
        payload.addProperty("securityQuestion", securityQuestion);
        payload.addProperty("securityAnswerHash", securityAnswerHash);

        return request(ProtocolAction.REGISTER, payload)
                .thenApply(response -> response.getPayload().get("username").getAsString());
    }

    public CompletableFuture<AccountProfile> login(
            String username,
            String passwordHash
    ) {
        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        payload.addProperty("passwordHash", passwordHash);

        return request(ProtocolAction.LOGIN, payload).thenApply(response -> {
            String token = response.getPayload().get("authToken").getAsString();
            client.setAuthToken(token);
            lastUsername = username;
            lastPasswordHash = passwordHash;
            return profile(response);
        });
    }

    public CompletableFuture<Boolean> usernameAvailable(String username) {
        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        return request(ProtocolAction.CHECK_USERNAME, payload)
                .thenApply(response -> response.getPayload()
                        .get("available").getAsBoolean());
    }

    /** Recreates an authenticated server session after a socket/server restart. */
    public CompletableFuture<Void> restoreSession() {
        String username = lastUsername;
        String passwordHash = lastPasswordHash;
        if (username == null || passwordHash == null) {
            return CompletableFuture.failedFuture(new NetworkClientException(
                    "Online play requires a server login. Return to Login and sign in."));
        }
        return login(username, passwordHash).thenApply(ignored -> null);
    }

    public CompletableFuture<AccountProfile> getProfile() {
        return authenticatedRequest(ProtocolAction.GET_PROFILE, new JsonObject())
                .thenApply(this::profile);
    }

    public CompletableFuture<AccountProfile> updateProfile(
            AccountProfile profile,
            String passwordHash
    ) {
        if (profile == null || passwordHash == null || passwordHash.isBlank()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(
                    "Account profile and password hash are required."));
        }
        JsonObject payload = new JsonObject();
        payload.add("profile", profile.toJson());
        payload.addProperty("passwordHash", passwordHash);
        payload.addProperty(
                "currentPasswordHash",
                lastPasswordHash == null ? passwordHash : lastPasswordHash
        );
        return authenticatedRequest(ProtocolAction.UPDATE_PROFILE, payload)
                .thenApply(response -> {
            AccountProfile updated = profile(response);
            lastUsername = updated.getUsername();
            lastPasswordHash = passwordHash;
            return updated;
        });
    }

    public CompletableFuture<List<AccountProfile>> getLeaderboard() {
        return authenticatedRequest(ProtocolAction.GET_LEADERBOARD, new JsonObject())
                .thenApply(response -> {
                    List<AccountProfile> profiles = new ArrayList<>();
                    for (var element : response.getPayload()
                            .getAsJsonArray("profiles")) {
                        profiles.add(AccountProfile.fromJson(
                                element.getAsJsonObject()));
                    }
                    return List.copyOf(profiles);
                });
    }

    public CompletableFuture<Void> logout() {
        return authenticatedRequest(ProtocolAction.LOGOUT, new JsonObject())
                .thenAccept(ignored -> { })
                .whenComplete((ignored, failure) -> {
                    // Logout is also a local state transition. Never retain an
                    // old token/credential pair merely because the socket closed
                    // while the server-side logout was in flight.
                    client.setAuthToken(null);
                    lastUsername = null;
                    lastPasswordHash = null;
                });
    }

    public GameClient getGameClient() {
        return client;
    }

    public boolean hasSessionCredentials() {
        return lastUsername != null && lastPasswordHash != null;
    }

    private CompletableFuture<NetworkMessage> request(
            String action,
            JsonObject payload
    ) {
        return rawRequest(action, payload).thenApply(this::requireSuccess);
    }

    private CompletableFuture<NetworkMessage> authenticatedRequest(
            String action,
            JsonObject payload
    ) {
        return rawRequest(action, payload)
                .thenCompose(response -> {
                    if (!Boolean.FALSE.equals(response.getSuccess())
                            || !network.protocol.ProtocolErrorCode.NOT_AUTHENTICATED
                                    .name().equals(response.getErrorCode())
                            || lastUsername == null || lastPasswordHash == null) {
                        return CompletableFuture.completedFuture(response);
                    }
                    client.setAuthToken(null);
                    return login(lastUsername, lastPasswordHash)
                            .thenCompose(ignored -> rawRequest(action, payload));
                })
                .thenApply(this::requireSuccess);
    }

    private CompletableFuture<NetworkMessage> rawRequest(
            String action,
            JsonObject payload
    ) {
        return client.connectAsync()
                .thenCompose(ignored -> client.request(action, payload));
    }

    private NetworkMessage requireSuccess(NetworkMessage response) {
        if (!Boolean.TRUE.equals(response.getSuccess())) {
            throw new ServerResponseException(
                    response.getErrorCode(), response.getErrorMessage());
        }
        return response;
    }

    private AccountProfile profile(NetworkMessage response) {
        return AccountProfile.fromJson(
                response.getPayload().getAsJsonObject("profile"));
    }

    public CompletableFuture<AccountProfile> submitScoredGameResult(int score) {
        JsonObject payload = new JsonObject();
        payload.addProperty("score", score);
        return authenticatedRequest(ProtocolAction.SUBMIT_SCORED_GAME_RESULT, payload)
                .thenApply(this::profile);
    }
}
