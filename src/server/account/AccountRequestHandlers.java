package server.account;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolErrorCode;
import network.protocol.account.AccountProfile;
import server.ClientSession;
import server.ServerRequestRouter;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Registration, login and authenticated-profile endpoints. */
public final class AccountRequestHandlers {
    private static final Pattern USERNAME = Pattern.compile("^[a-zA-Z0-9-]+$");
    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-fA-F]{64}$");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ServerAccountStore accounts;
    private final Consumer<String> authenticationCleared;

    public AccountRequestHandlers(ServerAccountStore accounts) {
        this(accounts, ignored -> { });
    }

    public AccountRequestHandlers(
            ServerAccountStore accounts,
            Consumer<String> authenticationCleared
    ) {
        if (accounts == null) {
            throw new IllegalArgumentException("Server account store is required.");
        }
        this.accounts = accounts;
        this.authenticationCleared = authenticationCleared == null
                ? ignored -> { } : authenticationCleared;
    }

    public void registerWith(ServerRequestRouter router) {
        router.register(ProtocolAction.REGISTER, this::register);
        router.register(ProtocolAction.CHECK_USERNAME, this::checkUsername);
        router.register(ProtocolAction.LOGIN, this::login);
        router.register(ProtocolAction.GET_PROFILE, this::getProfile);
        router.register(ProtocolAction.UPDATE_PROFILE, this::updateProfile);
        router.register(ProtocolAction.LOGOUT, this::logout);
        router.register(ProtocolAction.GET_LEADERBOARD, this::getLeaderboard);
        router.register(ProtocolAction.SUBMIT_SCORED_GAME_RESULT, this::submitScoredGameResult);
    }

    private NetworkMessage register(ClientSession client, NetworkMessage request) {
        JsonObject payload = request.getPayload();
        String username = string(payload, "username");
        String passwordHash = string(payload, "passwordHash");
        String nickname = string(payload, "nickname");
        String email = string(payload, "email");
        String gender = string(payload, "gender");
        String question = string(payload, "securityQuestion");
        String answerHash = string(payload, "securityAnswerHash");

        String validationError = validateRegistration(
                username, passwordHash, nickname, email, gender, question, answerHash);
        if (validationError != null) {
            return NetworkMessage.errorResponse(
                    request, ProtocolErrorCode.VALIDATION_ERROR, validationError);
        }

        try {
            if (!accounts.register(
                    username,
                    passwordHash,
                    nickname,
                    email,
                    gender,
                    question,
                    answerHash
            )) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USERNAME_TAKEN,
                        "Username is already taken."
                );
            }
        } catch (RuntimeException exception) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.SERVER_STORAGE_ERROR,
                    "The server could not save the account."
            );
        }

        JsonObject response = new JsonObject();
        response.addProperty("username", username);
        return NetworkMessage.response(request, response);
    }

    private NetworkMessage checkUsername(ClientSession client, NetworkMessage request) {
        String username = string(request.getPayload(), "username");
        if (!USERNAME.matcher(username).matches()) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "Incorrect username format."
            );
        }
        JsonObject response = new JsonObject();
        response.addProperty("username", username);
        response.addProperty("available", accounts.findProfile(username) == null);
        return NetworkMessage.response(request, response);
    }

    private NetworkMessage login(ClientSession client, NetworkMessage request) {
        String username = string(request.getPayload(), "username");
        String passwordHash = string(request.getPayload(), "passwordHash");
        String currentUsername = client.getAuthenticatedUsername();
        if (username.isBlank() || !SHA_256.matcher(passwordHash).matches()) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.INVALID_CREDENTIALS,
                    "Wrong username or password."
            );
        }

        AccountProfile profile = accounts.authenticate(username, passwordHash);
        if (profile == null) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.INVALID_CREDENTIALS,
                    "Wrong username or password."
            );
        }

        // A login with valid credentials is allowed to replace an existing
        // identity on this socket. This also closes the small UI race where the
        // user reaches Login before the asynchronous LOGOUT response returns.
        if (currentUsername != null && !currentUsername.equals(username)) {
            authenticationCleared.accept(currentUsername);
            client.clearAuthentication();
        }

        String authToken = newAuthToken();
        client.authenticate(username, authToken);

        JsonObject response = new JsonObject();
        response.addProperty("authToken", authToken);
        response.add("profile", profile.toJson());
        return NetworkMessage.response(request, response);
    }

    private NetworkMessage getProfile(ClientSession client, NetworkMessage request) {
        if (!client.isAuthorized(request.getAuthToken())) {
            return notAuthenticated(request);
        }
        AccountProfile profile = accounts.findProfile(client.getAuthenticatedUsername());
        if (profile == null) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.ACCOUNT_NOT_FOUND,
                    "Account no longer exists."
            );
        }
        JsonObject response = new JsonObject();
        response.add("profile", profile.toJson());
        return NetworkMessage.response(request, response);
    }

    private NetworkMessage updateProfile(ClientSession client, NetworkMessage request) {
        if (!client.isAuthorized(request.getAuthToken())) {
            return notAuthenticated(request);
        }
        JsonObject payload = request.getPayload();
        JsonElement profileElement = payload.get("profile");
        String passwordHash = string(payload, "passwordHash");
        String currentPasswordHash = string(payload, "currentPasswordHash");
        if (currentPasswordHash.isBlank()) {
            // Backward compatibility for older clients that only sent one hash.
            currentPasswordHash = passwordHash;
        }
        if (profileElement == null || !profileElement.isJsonObject()) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "Account profile is required."
            );
        }

        AccountProfile profile;
        try {
            profile = AccountProfile.fromJson(profileElement.getAsJsonObject());
        } catch (RuntimeException exception) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "Account profile is invalid."
            );
        }
        String validationError = validateProfile(profile, passwordHash);
        if (validationError != null) {
            return NetworkMessage.errorResponse(
                    request, ProtocolErrorCode.VALIDATION_ERROR, validationError);
        }

        String previousUsername = client.getAuthenticatedUsername();
        if (!SHA_256.matcher(currentPasswordHash).matches()
                || accounts.authenticate(previousUsername, currentPasswordHash) == null) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.INVALID_CREDENTIALS,
                    "Current password is incorrect."
            );
        }

        ServerAccountStore.UpdateStatus status;
        try {
            status = accounts.updateProfile(
                    previousUsername, profile, passwordHash);
        } catch (RuntimeException exception) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.SERVER_STORAGE_ERROR,
                    "The server could not save the account profile."
            );
        }
        if (status == ServerAccountStore.UpdateStatus.ACCOUNT_NOT_FOUND) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.ACCOUNT_NOT_FOUND,
                    "Account no longer exists."
            );
        }
        if (status == ServerAccountStore.UpdateStatus.USERNAME_TAKEN) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.USERNAME_TAKEN,
                    "Username is already taken."
            );
        }

        AccountProfile stored = accounts.findProfile(profile.getUsername());
        if (stored == null) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.SERVER_STORAGE_ERROR,
                    "The server saved the account but could not reload the profile."
            );
        }

        client.authenticate(stored.getUsername(), request.getAuthToken());
        JsonObject response = new JsonObject();
        response.add("profile", stored.toJson());
        return NetworkMessage.response(request, response);
    }

    private NetworkMessage logout(ClientSession client, NetworkMessage request) {
        if (!client.isAuthorized(request.getAuthToken())) {
            return notAuthenticated(request);
        }
        String username = client.getAuthenticatedUsername();
        client.clearAuthentication();
        authenticationCleared.accept(username);
        return NetworkMessage.response(request, new JsonObject());
    }

    private NetworkMessage getLeaderboard(ClientSession client, NetworkMessage request) {
        if (!client.isAuthorized(request.getAuthToken())) {
            return notAuthenticated(request);
        }
        JsonArray profiles = new JsonArray();
        for (AccountProfile profile : accounts.allProfiles()) {
            profiles.add(profile.toJson());
        }
        JsonObject response = new JsonObject();
        response.add("profiles", profiles);
        return NetworkMessage.response(request, response);
    }

    private NetworkMessage submitScoredGameResult(ClientSession client, NetworkMessage request) {
        if (!client.isAuthorized(request.getAuthToken())) {
            return notAuthenticated(request);
        }
        JsonObject payload = request.getPayload();
        JsonElement scoreElement = payload.get("score");
        if (scoreElement == null || !scoreElement.isJsonPrimitive() || scoreElement.getAsInt() < 0) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "Scored-game result must be a non-negative number."
            );
        }
        int score = scoreElement.getAsInt();
        String username = client.getAuthenticatedUsername();

        ServerAccountStore.UpdateStatus status;
        try {
            status = accounts.submitScoredGameResult(username, score);
        } catch (RuntimeException exception) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.SERVER_STORAGE_ERROR,
                    "The server could not save the scored-game result."
            );
        }
        if (status == ServerAccountStore.UpdateStatus.ACCOUNT_NOT_FOUND) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.ACCOUNT_NOT_FOUND,
                    "Account no longer exists."
            );
        }

        AccountProfile updated = accounts.findProfile(username);
        JsonObject response = new JsonObject();
        response.add("profile", updated.toJson());
        return NetworkMessage.response(request, response);
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private String validateRegistration(
            String username,
            String passwordHash,
            String nickname,
            String email,
            String gender,
            String question,
            String answerHash
    ) {
        if (!USERNAME.matcher(username).matches()) {
            return "Incorrect username format.";
        }
        if (!SHA_256.matcher(passwordHash).matches()) {
            return "Password hash is invalid.";
        }
        if (nickname.length() < 3 || nickname.length() > 30) {
            return "Nickname must be between 3 and 30 characters.";
        }
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            return "Email address is invalid.";
        }
        if (!"male".equals(gender) && !"female".equals(gender)) {
            return "Gender must be male or female.";
        }
        if (question.isBlank()) {
            return "Security question is required.";
        }
        if (!SHA_256.matcher(answerHash).matches()) {
            return "Security answer hash is invalid.";
        }
        return null;
    }

    private String validateProfile(AccountProfile profile, String passwordHash) {
        if (!USERNAME.matcher(profile.getUsername()).matches()) {
            return "Incorrect username format.";
        }
        if (!SHA_256.matcher(passwordHash).matches()) {
            return "Password hash is invalid.";
        }
        if (profile.getNickname().length() < 3
                || profile.getNickname().length() > 30) {
            return "Nickname must be between 3 and 30 characters.";
        }
        if (!profile.getEmail().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            return "Email address is invalid.";
        }
        if (!"male".equals(profile.getGender())
                && !"female".equals(profile.getGender())) {
            return "Gender must be male or female.";
        }
        return null;
    }

    private NetworkMessage notAuthenticated(NetworkMessage request) {
        return NetworkMessage.errorResponse(
                request,
                ProtocolErrorCode.NOT_AUTHENTICATED,
                "Log in before using this operation."
        );
    }

    private static String string(JsonObject payload, String name) {
        JsonElement value = payload.get(name);
        return value == null || value.isJsonNull() ? "" : value.getAsString().trim();
    }

    private static String newAuthToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
