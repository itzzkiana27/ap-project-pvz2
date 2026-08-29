package server.match;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolErrorCode;
import network.protocol.match.MatchReaction;
import network.protocol.match.MatchSnapshot;
import network.protocol.match.ReactionType;
import server.ClientSession;
import server.ConnectionRegistry;
import server.ServerRequestRouter;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Owns authoritative match clocks, role validation and state broadcasts. */
public final class NetworkMatchService implements AutoCloseable {
    private final ConnectionRegistry connections;
    private final Clock timeSource;
    private final Map<String, NetworkIZombieMatch> matches = new ConcurrentHashMap<>();
    private final Map<String, String> playerMatches = new ConcurrentHashMap<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(
            task -> {
                Thread thread = new Thread(task, "pvz-network-match-clock");
                thread.setDaemon(true);
                return thread;
            });
    private volatile Consumer<String> matchClosedListener = ignored -> { };

    public NetworkMatchService(ConnectionRegistry connections) {
        this(connections, Clock.systemUTC());
    }

    public NetworkMatchService(ConnectionRegistry connections, Clock timeSource) {
        if (connections == null || timeSource == null) {
            throw new IllegalArgumentException("Connections and clock are required.");
        }
        this.connections = connections;
        this.timeSource = timeSource;
        clock.scheduleAtFixedRate(this::tickMatches, 100L, 100L, TimeUnit.MILLISECONDS);
    }

    public void registerWith(ServerRequestRouter router) {
        router.register(ProtocolAction.JOIN_MATCH, this::joinMatch);
        router.register(ProtocolAction.GET_MATCH_STATE, this::getMatchState);
        router.register(ProtocolAction.SUBMIT_MATCH_ACTION, this::submitAction);
        router.register(ProtocolAction.LEAVE_MATCH, this::leaveMatch);
        router.register(ProtocolAction.SEND_REACTION, this::sendReaction);
    }

    public void setMatchClosedListener(Consumer<String> listener) {
        matchClosedListener = listener == null ? ignored -> { } : listener;
    }

    public void createMatch(
            String matchId,
            String plantsUsername,
            String zombiesUsername,
            int levelNumber
    ) {
        NetworkIZombieMatch match = new NetworkIZombieMatch(
                matchId, plantsUsername, zombiesUsername, levelNumber);
        if (matches.putIfAbsent(matchId, match) != null) {
            throw new IllegalStateException("Duplicate match id: " + matchId);
        }
        playerMatches.put(plantsUsername, matchId);
        playerMatches.put(zombiesUsername, matchId);
    }

    public void disconnect(String username, String reason) {
        String matchId = playerMatches.get(username);
        NetworkIZombieMatch match = matchId == null ? null : matches.get(matchId);
        if (match == null || !match.hasPlayer(username)) return;
        match.forfeit(username);
        broadcast(ProtocolAction.MATCH_ENDED, match);
        closeMatch(match);
    }

    private NetworkMessage joinMatch(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) return notAuthenticated(request);
        try {
            NetworkIZombieMatch match = requireMatch(request, username);
            MatchSnapshot snapshot = match.join(username);
            if (match.isReady()) broadcast(ProtocolAction.MATCH_STATE, match);
            return NetworkMessage.response(request, snapshot.toJson());
        } catch (MatchRuleException exception) {
            return ruleError(request, exception);
        }
    }

    private NetworkMessage getMatchState(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) return notAuthenticated(request);
        try {
            return NetworkMessage.response(
                    request, requireMatch(request, username).snapshot().toJson());
        } catch (MatchRuleException exception) {
            return ruleError(request, exception);
        }
    }

    private NetworkMessage submitAction(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) return notAuthenticated(request);
        try {
            NetworkIZombieMatch match = requireMatch(request, username);
            String action = string(request.getPayload(), "matchAction");
            String unitType = string(request.getPayload(), "unitType");
            int column = integer(request.getPayload(), "column");
            int row = integer(request.getPayload(), "row");
            String message;
            if ("PLACE_PLANT".equals(action)) {
                message = match.placePlant(username, unitType, column, row);
            } else if ("PLACE_ZOMBIE".equals(action)) {
                message = match.placeZombie(username, unitType, column, row);
            } else if ("SHOVEL_PLANT".equals(action)) {
                message = match.shovelPlant(username, column, row);
            } else if ("USE_PLANT_FOOD".equals(action)) {
                message = match.usePlantFood(username, column, row);
            } else {
                throw new MatchRuleException(
                        ProtocolErrorCode.VALIDATION_ERROR,
                        "Unknown match action.");
            }
            JsonObject response = match.snapshot().toJson();
            response.addProperty("message", message);
            broadcast(ProtocolAction.MATCH_STATE, match);
            return NetworkMessage.response(request, response);
        } catch (MatchRuleException exception) {
            return ruleError(request, exception);
        }
    }

    private NetworkMessage leaveMatch(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) return notAuthenticated(request);
        try {
            NetworkIZombieMatch match = requireMatch(request, username);
            match.forfeit(username);
            MatchSnapshot snapshot = match.snapshot();
            broadcast(ProtocolAction.MATCH_ENDED, match);
            closeMatch(match);
            return NetworkMessage.response(request, snapshot.toJson());
        } catch (MatchRuleException exception) {
            return ruleError(request, exception);
        }
    }

    private NetworkMessage sendReaction(ClientSession client, NetworkMessage request) {
        String username = authenticatedUsername(client, request);
        if (username == null) return notAuthenticated(request);
        try {
            NetworkIZombieMatch match = requireMatch(request, username);
            if (!match.isReady() || match.isFinished()) {
                throw new MatchRuleException(
                        match.isFinished()
                                ? ProtocolErrorCode.MATCH_FINISHED
                                : ProtocolErrorCode.MATCH_NOT_READY,
                        "Reactions are available only during a running match.");
            }
            ReactionType type = ReactionType.fromId(
                    string(request.getPayload(), "reactionId"));
            if (type == null) {
                throw new MatchRuleException(
                        ProtocolErrorCode.VALIDATION_ERROR,
                        "Choose one of the nine prepared reactions.");
            }
            MatchReaction reaction = new MatchReaction(
                    match.getMatchId(), username, type, timeSource.millis());
            String opponent = match.opponentOf(username);
            if (!connections.sendToUser(opponent, NetworkMessage.event(
                    ProtocolAction.MATCH_REACTION, reaction.toJson()))) {
                throw new MatchRuleException(
                        ProtocolErrorCode.USER_OFFLINE,
                        "The opponent is no longer online.");
            }
            return NetworkMessage.response(request, reaction.toJson());
        } catch (MatchRuleException exception) {
            return ruleError(request, exception);
        }
    }

    private void tickMatches() {
        for (NetworkIZombieMatch match : new ArrayList<>(matches.values())) {
            try {
                if (!match.advanceOneTick()) continue;
                if (match.isFinished()) {
                    broadcast(ProtocolAction.MATCH_ENDED, match);
                    closeMatch(match);
                } else {
                    broadcast(ProtocolAction.MATCH_STATE, match);
                }
            } catch (RuntimeException exception) {
                System.err.println("network match tick failed: " + exception.getMessage());
            }
        }
    }

    private NetworkIZombieMatch requireMatch(
            NetworkMessage request,
            String username
    ) {
        String matchId = string(request.getPayload(), "matchId");
        NetworkIZombieMatch match = matches.get(matchId);
        if (match == null) {
            throw new MatchRuleException(
                    ProtocolErrorCode.MATCH_NOT_FOUND,
                    "The match no longer exists.");
        }
        if (!match.hasPlayer(username)) {
            throw new MatchRuleException(
                    ProtocolErrorCode.NOT_MATCH_PLAYER,
                    "You are not a player in this match.");
        }
        return match;
    }

    private void broadcast(String action, NetworkIZombieMatch match) {
        NetworkMessage event = NetworkMessage.event(action, match.snapshot().toJson());
        connections.sendToUser(match.getPlantsUsername(), event);
        connections.sendToUser(match.getZombiesUsername(), event);
    }

    private void closeMatch(NetworkIZombieMatch match) {
        if (!matches.remove(match.getMatchId(), match)) return;
        playerMatches.remove(match.getPlantsUsername(), match.getMatchId());
        playerMatches.remove(match.getZombiesUsername(), match.getMatchId());
        matchClosedListener.accept(match.getMatchId());
    }

    private String authenticatedUsername(ClientSession client, NetworkMessage request) {
        return client.isAuthorized(request.getAuthToken())
                ? client.getAuthenticatedUsername() : null;
    }

    private NetworkMessage notAuthenticated(NetworkMessage request) {
        return NetworkMessage.errorResponse(
                request,
                ProtocolErrorCode.NOT_AUTHENTICATED,
                "Log in before joining a network match.");
    }

    private static NetworkMessage ruleError(
            NetworkMessage request,
            MatchRuleException exception
    ) {
        return NetworkMessage.errorResponse(
                request, exception.getErrorCode(), exception.getMessage());
    }

    private static String string(JsonObject payload, String name) {
        JsonElement value = payload.get(name);
        return value == null || value.isJsonNull() ? "" : value.getAsString().trim();
    }

    private static int integer(JsonObject payload, String name) {
        JsonElement value = payload.get(name);
        if (value == null || value.isJsonNull()) {
            throw new MatchRuleException(
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "Missing " + name + ".");
        }
        try {
            return value.getAsInt();
        } catch (RuntimeException exception) {
            throw new MatchRuleException(
                    ProtocolErrorCode.VALIDATION_ERROR,
                    "Invalid " + name + ".");
        }
    }

    @Override
    public void close() {
        clock.shutdownNow();
        matches.clear();
        playerMatches.clear();
    }
}
