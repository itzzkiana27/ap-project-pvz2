package network.protocol.matchmaking;

import com.google.gson.JsonObject;

/** Immutable invitation delivered by the server to the requested opponent. */
public record MatchInvite(
        String inviteId,
        String fromUsername,
        long createdAtEpochMillis,
        int levelNumber
) {
    public static MatchInvite fromJson(JsonObject json) {
        if (json == null) {
            throw new IllegalArgumentException("Match invite payload is required.");
        }
        return new MatchInvite(
                json.get("inviteId").getAsString(),
                json.get("fromUsername").getAsString(),
                json.get("createdAtEpochMillis").getAsLong(),
                json.has("levelNumber") ? json.get("levelNumber").getAsInt() : 1
        );
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("inviteId", inviteId);
        json.addProperty("fromUsername", fromUsername);
        json.addProperty("createdAtEpochMillis", createdAtEpochMillis);
        json.addProperty("levelNumber", levelNumber);
        return json;
    }
}
