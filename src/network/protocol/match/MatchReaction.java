package network.protocol.match;

import com.google.gson.JsonObject;

/** One server-validated reaction delivered to the opposing player. */
public record MatchReaction(
        String matchId,
        String senderUsername,
        ReactionType reaction,
        long sentAtEpochMillis
) {
    public MatchReaction {
        if (matchId == null || matchId.isBlank()
                || senderUsername == null || senderUsername.isBlank()
                || reaction == null) {
            throw new IllegalArgumentException("A match reaction requires a match, sender and type.");
        }
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("matchId", matchId);
        json.addProperty("senderUsername", senderUsername);
        json.addProperty("reactionId", reaction.name());
        json.addProperty("category", reaction.getCategory());
        json.addProperty("displayText", reaction.getDisplayText());
        json.addProperty("sentAtEpochMillis", sentAtEpochMillis);
        return json;
    }

    public static MatchReaction fromJson(JsonObject json) {
        if (json == null) {
            throw new IllegalArgumentException("Reaction payload is required.");
        }
        ReactionType reaction = ReactionType.fromId(
                json.get("reactionId").getAsString());
        if (reaction == null) {
            throw new IllegalArgumentException("Unknown reaction id.");
        }
        return new MatchReaction(
                json.get("matchId").getAsString(),
                json.get("senderUsername").getAsString(),
                reaction,
                json.get("sentAtEpochMillis").getAsLong()
        );
    }
}
