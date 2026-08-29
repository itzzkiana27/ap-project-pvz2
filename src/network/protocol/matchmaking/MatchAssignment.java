package network.protocol.matchmaking;

import com.google.gson.JsonObject;

/** Match identity, opponent and side assigned to one authenticated player. */
public record MatchAssignment(
        String matchId,
        String opponentUsername,
        MatchRole role,
        int levelNumber
) {
    public static MatchAssignment fromJson(JsonObject json) {
        if (json == null) {
            throw new IllegalArgumentException("Match assignment payload is required.");
        }
        return new MatchAssignment(
                json.get("matchId").getAsString(),
                json.get("opponentUsername").getAsString(),
                MatchRole.valueOf(json.get("role").getAsString()),
                json.has("levelNumber") ? json.get("levelNumber").getAsInt() : 1
        );
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("matchId", matchId);
        json.addProperty("opponentUsername", opponentUsername);
        json.addProperty("role", role.name());
        json.addProperty("levelNumber", levelNumber);
        return json;
    }
}
