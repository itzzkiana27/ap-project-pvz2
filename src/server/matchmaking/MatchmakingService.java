package server.matchmaking;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolErrorCode;
import network.protocol.matchmaking.MatchAssignment;
import network.protocol.matchmaking.MatchInvite;
import network.protocol.matchmaking.MatchRole;
import server.ClientSession;
import server.ConnectionRegistry;
import server.ServerRequestRouter;
import server.account.ServerAccountStore;
import server.match.NetworkMatchService;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-owned presence, direct invitations and random matchmaking for
 * networked I, Zombie. All state transitions are serialized on one lock.
 */
public final class MatchmakingService {
    private final ServerAccountStore accounts;
    private final ConnectionRegistry connections;
    private final Clock clock;
    private final NetworkMatchService networkMatches;
    private final Object lock = new Object();
    private final Map<String, PendingInvite> invites = new LinkedHashMap<>();
    private final Deque<WaitingPlayer> randomQueue = new ArrayDeque<>();
    private final Map<String, String> playerMatchIds = new HashMap<>();
    private final Map<String, MatchPair> matches = new HashMap<>();

    public MatchmakingService(
            ServerAccountStore accounts,
            ConnectionRegistry connections,
            Clock clock,
            NetworkMatchService networkMatches
    ) {
        if (accounts == null || connections == null || clock == null
                || networkMatches == null) {
            throw new IllegalArgumentException(
                    "Accounts, connections and clock are required.");
        }
        this.accounts = accounts;
        this.connections = connections;
        this.clock = clock;
        this.networkMatches = networkMatches;
    }

    public void registerWith(ServerRequestRouter router) {
        router.register(ProtocolAction.INVITE_PLAYER, this::invitePlayer);
        router.register(ProtocolAction.RESPOND_TO_INVITE, this::respondToInvite);
        router.register(ProtocolAction.CANCEL_INVITE, this::cancelInvite);
        router.register(ProtocolAction.JOIN_RANDOM_QUEUE, this::joinRandomQueue);
        router.register(ProtocolAction.LEAVE_RANDOM_QUEUE, this::leaveRandomQueue);
    }

    /** Removes transient matchmaking state after the user's final session closes. */
    public void onDisconnected(ClientSession session) {
        if (session == null) {
            return;
        }
        String username = session.getAuthenticatedUsername();
        if (username != null && !connections.isOnline(username)) {
            clearUser(username, "Opponent disconnected.");
        }
    }

    /** Called after LOGOUT has cleared the session's authentication. */
    public void onAuthenticationCleared(String username) {
        if (username != null && !connections.isOnline(username)) {
            clearUser(username, "Opponent logged out.");
        }
    }

    private NetworkMessage invitePlayer(ClientSession client, NetworkMessage request) {
        String sender = authenticatedUsername(client, request);
        if (sender == null) {
            return notAuthenticated(request);
        }
        String target = string(request.getPayload(), "targetUsername");
        int levelNumber = integer(request.getPayload(), "levelNumber", 1);
        if (target.isBlank() || target.equals(sender)) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    target.equals(sender)
                            ? "You cannot invite yourself."
                            : "Opponent username is required."
            );
        }
        if (levelNumber < 1 || levelNumber > 3) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "I, Zombie level must be between 1 and 3."
            );
        }
        if (accounts.findProfile(target) == null) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.ACCOUNT_NOT_FOUND,
                    "No account exists with that username."
            );
        }

        synchronized (lock) {
            if (!connections.isOnline(target)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USER_OFFLINE,
                        "That user is currently offline."
                );
            }
            if (isBusy(sender) || isBusy(target)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USER_BUSY,
                        "One of the players is already matchmaking or in a match."
                );
            }

            PendingInvite pending = new PendingInvite(
                    UUID.randomUUID().toString(), sender, target,
                    clock.millis(), levelNumber);
            invites.put(pending.inviteId(), pending);

            MatchInvite invite = new MatchInvite(
                    pending.inviteId(), sender, pending.createdAtEpochMillis(),
                    pending.levelNumber());
            if (!connections.sendToUser(target, NetworkMessage.event(
                    ProtocolAction.MATCH_INVITE_RECEIVED, invite.toJson()))) {
                invites.remove(pending.inviteId());
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USER_OFFLINE,
                        "That user disconnected before the invitation was delivered."
                );
            }

            JsonObject response = new JsonObject();
            response.addProperty("inviteId", pending.inviteId());
            response.addProperty("status", "PENDING");
            return NetworkMessage.response(request, response);
        }
    }

    private NetworkMessage respondToInvite(ClientSession client, NetworkMessage request) {
        String recipient = authenticatedUsername(client, request);
        if (recipient == null) {
            return notAuthenticated(request);
        }
        String inviteId = string(request.getPayload(), "inviteId");
        boolean accepted = booleanValue(request.getPayload(), "accepted");

        synchronized (lock) {
            PendingInvite invite = invites.get(inviteId);
            if (invite == null) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.INVITE_NOT_FOUND,
                        "The invitation no longer exists."
                );
            }
            if (!invite.recipient().equals(recipient)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.NOT_INVITE_RECIPIENT,
                        "Only the invited player can answer this invitation."
                );
            }
            invites.remove(inviteId);

            JsonObject response = new JsonObject();
            response.addProperty("inviteId", inviteId);
            if (!accepted) {
                response.addProperty("status", "REJECTED");
                JsonObject event = new JsonObject();
                event.addProperty("inviteId", inviteId);
                event.addProperty("byUsername", recipient);
                connections.sendToUser(invite.sender(), NetworkMessage.event(
                        ProtocolAction.MATCH_INVITE_DECLINED, event));
                return NetworkMessage.response(request, response);
            }

            if (!connections.isOnline(invite.sender())) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USER_OFFLINE,
                        "The inviting player is no longer online."
                );
            }
            if (hasActiveMatch(invite.sender()) || hasActiveMatch(recipient)
                    || isQueued(invite.sender())
                    || isQueued(recipient)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USER_BUSY,
                        "One of the players is no longer available."
                );
            }

            MatchAssignment recipientAssignment = createMatch(
                    recipient, invite.sender(), MatchRole.PLANTS,
                    invite.levelNumber());
            response.addProperty("status", "ACCEPTED");
            response.add("assignment", recipientAssignment.toJson());
            return NetworkMessage.response(request, response);
        }
    }

    private NetworkMessage cancelInvite(ClientSession client, NetworkMessage request) {
        String sender = authenticatedUsername(client, request);
        if (sender == null) {
            return notAuthenticated(request);
        }
        String inviteId = string(request.getPayload(), "inviteId");
        synchronized (lock) {
            PendingInvite invite = invites.get(inviteId);
            if (invite == null) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.INVITE_NOT_FOUND,
                        "The invitation no longer exists."
                );
            }
            if (!invite.sender().equals(sender)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.NOT_INVITE_SENDER,
                        "Only the inviting player can cancel this invitation."
                );
            }
            invites.remove(inviteId);
            sendCancellation(invite.recipient(), "Invitation was cancelled.");
            JsonObject response = new JsonObject();
            response.addProperty("status", "CANCELLED");
            return NetworkMessage.response(request, response);
        }
    }

    private NetworkMessage joinRandomQueue(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) {
            return notAuthenticated(request);
        }
        int levelNumber = integer(request.getPayload(), "levelNumber", 1);
        if (levelNumber < 1 || levelNumber > 3) {
            return NetworkMessage.errorResponse(
                    request,
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "I, Zombie level must be between 1 and 3."
            );
        }

        synchronized (lock) {
            if (hasActiveMatch(username) || hasPendingInvite(username)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.USER_BUSY,
                        "Finish the current invitation or match first."
                );
            }
            JsonObject response = new JsonObject();
            if (isQueued(username)) {
                response.addProperty("status", "WAITING");
                return NetworkMessage.response(request, response);
            }

            WaitingPlayer opponent = nextWaitingOpponent(username, levelNumber);
            if (opponent == null) {
                randomQueue.addLast(new WaitingPlayer(username, levelNumber));
                response.addProperty("status", "WAITING");
                return NetworkMessage.response(request, response);
            }

            MatchAssignment assignment = createMatch(
                    username, opponent.username(), MatchRole.ZOMBIES, levelNumber);
            response.addProperty("status", "MATCHED");
            response.add("assignment", assignment.toJson());
            return NetworkMessage.response(request, response);
        }
    }

    private NetworkMessage leaveRandomQueue(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) {
            return notAuthenticated(request);
        }
        synchronized (lock) {
            if (!removeQueued(username)) {
                return NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.NOT_IN_RANDOM_QUEUE,
                        "You are not waiting for a random opponent."
                );
            }
            JsonObject response = new JsonObject();
            response.addProperty("status", "LEFT_QUEUE");
            return NetworkMessage.response(request, response);
        }
    }

    private MatchAssignment createMatch(
            String player,
            String opponent,
            MatchRole playerRole,
            int levelNumber
    ) {
        String matchId = UUID.randomUUID().toString();
        MatchRole opponentRole = playerRole == MatchRole.PLANTS
                ? MatchRole.ZOMBIES : MatchRole.PLANTS;
        String plants = playerRole == MatchRole.PLANTS ? player : opponent;
        String zombies = playerRole == MatchRole.ZOMBIES ? player : opponent;
        MatchPair pair = new MatchPair(matchId, plants, zombies);
        matches.put(matchId, pair);
        playerMatchIds.put(player, matchId);
        playerMatchIds.put(opponent, matchId);
        networkMatches.createMatch(matchId, plants, zombies, levelNumber);

        MatchAssignment playerAssignment = new MatchAssignment(
                matchId, opponent, playerRole, levelNumber);
        MatchAssignment opponentAssignment = new MatchAssignment(
                matchId, player, opponentRole, levelNumber);
        connections.sendToUser(player, NetworkMessage.event(
                ProtocolAction.MATCH_FOUND, playerAssignment.toJson()));
        connections.sendToUser(opponent, NetworkMessage.event(
                ProtocolAction.MATCH_FOUND, opponentAssignment.toJson()));
        return playerAssignment;
    }

    private WaitingPlayer nextWaitingOpponent(String username, int levelNumber) {
        int candidates = randomQueue.size();
        for (int index = 0; index < candidates; index++) {
            WaitingPlayer candidate = randomQueue.removeFirst();
            if (!connections.isOnline(candidate.username())
                    || hasActiveMatch(candidate.username())
                    || hasPendingInvite(candidate.username())) {
                continue;
            }
            if (!candidate.username().equals(username)
                    && candidate.levelNumber() == levelNumber) {
                return candidate;
            }
            randomQueue.addLast(candidate);
        }
        return null;
    }

    private void clearUser(String username, String reason) {
        synchronized (lock) {
            removeQueued(username);
            Iterator<PendingInvite> iterator = invites.values().iterator();
            while (iterator.hasNext()) {
                PendingInvite invite = iterator.next();
                if (invite.sender().equals(username)
                        || invite.recipient().equals(username)) {
                    String other = invite.sender().equals(username)
                            ? invite.recipient() : invite.sender();
                    iterator.remove();
                    sendCancellation(other, reason);
                }
            }

            String matchId = playerMatchIds.get(username);
            if (matchId != null) {
                networkMatches.disconnect(username, reason);
            }
        }
    }

    /** Releases busy-state bookkeeping after the authoritative match ends. */
    public void onMatchClosed(String matchId) {
        if (matchId == null) return;
        synchronized (lock) {
            MatchPair match = matches.remove(matchId);
            if (match != null) {
                playerMatchIds.remove(match.plants(), matchId);
                playerMatchIds.remove(match.zombies(), matchId);
            }
        }
    }

    private void sendCancellation(String username, String reason) {
        JsonObject payload = new JsonObject();
        payload.addProperty("reason", reason);
        connections.sendToUser(username, NetworkMessage.event(
                ProtocolAction.MATCHMAKING_CANCELLED, payload));
    }

    private boolean isBusy(String username) {
        return hasActiveMatch(username)
                || isQueued(username)
                || hasPendingInvite(username);
    }

    private boolean isQueued(String username) {
        for (WaitingPlayer waiting : randomQueue) {
            if (waiting.username().equals(username)) {
                return true;
            }
        }
        return false;
    }

    private boolean removeQueued(String username) {
        return randomQueue.removeIf(waiting -> waiting.username().equals(username));
    }

    private boolean hasActiveMatch(String username) {
        return playerMatchIds.containsKey(username);
    }

    private boolean hasPendingInvite(String username) {
        for (PendingInvite invite : invites.values()) {
            if (invite.sender().equals(username) || invite.recipient().equals(username)) {
                return true;
            }
        }
        return false;
    }

    private String authenticatedUsername(ClientSession client, NetworkMessage request) {
        return client.isAuthorized(request.getAuthToken())
                ? client.getAuthenticatedUsername() : null;
    }

    private NetworkMessage notAuthenticated(NetworkMessage request) {
        return NetworkMessage.errorResponse(
                request,
                ProtocolErrorCode.NOT_AUTHENTICATED,
                "Log in before entering matchmaking."
        );
    }

    private static String string(JsonObject payload, String name) {
        JsonElement value = payload.get(name);
        return value == null || value.isJsonNull() ? "" : value.getAsString().trim();
    }

    private static boolean booleanValue(JsonObject payload, String name) {
        JsonElement value = payload.get(name);
        return value != null && !value.isJsonNull() && value.getAsBoolean();
    }

    private static int integer(JsonObject payload, String name, int fallback) {
        JsonElement value = payload.get(name);
        return value == null || value.isJsonNull() ? fallback : value.getAsInt();
    }

    private record PendingInvite(
            String inviteId,
            String sender,
            String recipient,
            long createdAtEpochMillis,
            int levelNumber
    ) {
    }

    private record WaitingPlayer(String username, int levelNumber) {
    }

    private record MatchPair(String matchId, String plants, String zombies) {
    }
}
