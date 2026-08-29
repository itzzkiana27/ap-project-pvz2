package network.protocol.account;

import com.google.gson.JsonObject;

/** Password-free account snapshot returned to an authenticated game client. */
public final class AccountProfile {
    private final String username;
    private final String nickname;
    private final String email;
    private final String gender;
    private final int progress;
    private final int gamesPlayed;
    private final int coins;
    private final int gems;
    private final int highestMewPoint;
    private final boolean scoredGamePlayed;
    private final int completedLevelCount;
    private final int latestCompletedChapter;
    private final int latestCompletedLevel;
    private final int completedDailyQuests;
    private final int completedNonDailyQuests;
    private final int completedMiniGames;
    private final int plantFood;
    private final JsonObject gameData;


    public AccountProfile(
            String username, String nickname, String email, String gender,
            int progress, int gamesPlayed, int coins, int gems, int highestMewPoint,
            int completedLevelCount, int latestCompletedChapter, int latestCompletedLevel,
            int completedDailyQuests, int completedNonDailyQuests, int completedMiniGames,
            int plantFood
    ) {
        this(username, nickname, email, gender, progress, gamesPlayed, coins, gems,
                highestMewPoint, completedLevelCount, latestCompletedChapter, latestCompletedLevel,
                completedDailyQuests, completedNonDailyQuests, completedMiniGames, plantFood,
                new JsonObject());
    }

    public AccountProfile(
            String username, String nickname, String email, String gender,
            int progress, int gamesPlayed, int coins, int gems, int highestMewPoint,
            int completedLevelCount, int latestCompletedChapter, int latestCompletedLevel,
            int completedDailyQuests, int completedNonDailyQuests, int completedMiniGames,
            int plantFood, JsonObject gameData
    ) {
        this(username, nickname, email, gender, progress, gamesPlayed, coins, gems,
                highestMewPoint, completedLevelCount, latestCompletedChapter, latestCompletedLevel,
                completedDailyQuests, completedNonDailyQuests, completedMiniGames, plantFood,
                false, gameData);
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    public AccountProfile(
            String username, String nickname, String email, String gender,
            int progress, int gamesPlayed, int coins, int gems, int highestMewPoint,
            int completedLevelCount, int latestCompletedChapter, int latestCompletedLevel,
            int completedDailyQuests, int completedNonDailyQuests, int completedMiniGames,
            int plantFood, boolean scoredGamePlayed, JsonObject gameData
    ) {
        this.username = safe(username);
        this.nickname = safe(nickname);
        this.email = safe(email);
        this.gender = safe(gender);
        this.progress = nonNegative(progress);
        this.gamesPlayed = nonNegative(gamesPlayed);
        this.coins = nonNegative(coins);
        this.gems = nonNegative(gems);
        this.highestMewPoint = nonNegative(highestMewPoint);
        this.completedLevelCount = nonNegative(completedLevelCount);
        this.latestCompletedChapter = nonNegative(latestCompletedChapter);
        this.latestCompletedLevel = nonNegative(latestCompletedLevel);
        this.completedDailyQuests = nonNegative(completedDailyQuests);
        this.completedNonDailyQuests = nonNegative(completedNonDailyQuests);
        this.completedMiniGames = nonNegative(completedMiniGames);
        this.plantFood = nonNegative(plantFood);
        this.scoredGamePlayed = scoredGamePlayed;
        this.gameData = gameData == null ? new JsonObject() : gameData.deepCopy();
    }
    public static AccountProfile fromJson(JsonObject json) {
        if (json == null) {
            throw new IllegalArgumentException("Account profile JSON is required.");
        }
        return new AccountProfile(
                string(json, "username"),
                string(json, "nickname"),
                string(json, "email"),
                string(json, "gender"),
                integer(json, "progress"),
                integer(json, "gamesPlayed"),
                integer(json, "coins"),
                integer(json, "gems"),
                integer(json, "highestMewPoint"),
                integer(json, "completedLevelCount"),
                integer(json, "latestCompletedChapter"),
                integer(json, "latestCompletedLevel"),
                integer(json, "completedDailyQuests"),
                integer(json, "completedNonDailyQuests"),
                integer(json, "completedMiniGames"),
                integer(json, "plantFood"),
                json.has("scoredGamePlayed") && json.get("scoredGamePlayed").getAsBoolean(),
                json.has("gameData") && json.get("gameData").isJsonObject()
                        ? json.getAsJsonObject("gameData") : new JsonObject()
        );
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("username", username);
        json.addProperty("nickname", nickname);
        json.addProperty("email", email);
        json.addProperty("gender", gender);
        json.addProperty("progress", progress);
        json.addProperty("gamesPlayed", gamesPlayed);
        json.addProperty("coins", coins);
        json.addProperty("gems", gems);
        json.addProperty("highestMewPoint", highestMewPoint);
        json.addProperty("completedLevelCount", completedLevelCount);
        json.addProperty("latestCompletedChapter", latestCompletedChapter);
        json.addProperty("latestCompletedLevel", latestCompletedLevel);
        json.addProperty("completedDailyQuests", completedDailyQuests);
        json.addProperty("completedNonDailyQuests", completedNonDailyQuests);
        json.addProperty("completedMiniGames", completedMiniGames);
        json.addProperty("plantFood", plantFood);
        json.addProperty("scoredGamePlayed", scoredGamePlayed);
        json.add("gameData", gameData.deepCopy());
        return json;
    }

    public String getUsername() {
        return username;
    }

    public String getNickname() {
        return nickname;
    }

    public String getEmail() {
        return email;
    }

    public String getGender() {
        return gender;
    }

    public int getProgress() {
        return progress;
    }

    public int getGamesPlayed() {
        return gamesPlayed;
    }

    public int getCoins() {
        return coins;
    }

    public int getGems() {
        return gems;
    }

    public int getHighestMewPoint() {
        return highestMewPoint;
    }

    public int getCompletedLevelCount() {
        return completedLevelCount;
    }

    public int getLatestCompletedChapter() {
        return latestCompletedChapter;
    }

    public int getLatestCompletedLevel() {
        return latestCompletedLevel;
    }

    public int getCompletedDailyQuests() {
        return completedDailyQuests;
    }

    public int getCompletedNonDailyQuests() {
        return completedNonDailyQuests;
    }

    public int getCompletedMiniGames() {
        return completedMiniGames;
    }

    public int getPlantFood() {
        return plantFood;
    }

    public boolean isScoredGamePlayed() { return scoredGamePlayed; }

    public JsonObject getGameData() {
        return gameData.deepCopy();
    }

    private static String string(JsonObject json, String name) {
        return json.has(name) && !json.get(name).isJsonNull()
                ? json.get(name).getAsString() : "";
    }

    private static int integer(JsonObject json, String name) {
        return json.has(name) && !json.get(name).isJsonNull()
                ? json.get(name).getAsInt() : 0;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static int nonNegative(int value) {
        return Math.max(0, value);
    }
}
