package server.account;

import com.google.gson.JsonObject;
import network.protocol.account.AccountProfile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Complete server-only account record, including credential material. */
final class ServerAccountRecord {
    private String username;
    private String passwordHash;
    private String nickname;
    private String email;
    private String gender;
    private String securityQuestion;
    private String securityAnswerHash;

    private int progress;
    private int gamesPlayed;
    private int coins;
    private int gems;
    private int highestMewPoint;
    private boolean scoredGamePlayed;
    private int completedLevelCount;
    private int latestCompletedChapter;
    private int latestCompletedLevel;
    private int completedDailyQuests;
    private int completedNonDailyQuests;
    private int completedMiniGames;
    private int plantFood;
    private JsonObject gameData = new JsonObject();

    private ServerAccountRecord() {
        // Required by Gson.
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    ServerAccountRecord(
            String username,
            String passwordHash,
            String nickname,
            String email,
            String gender,
            String securityQuestion,
            String securityAnswerHash
    ) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.email = email;
        this.gender = gender;
        this.securityQuestion = securityQuestion;
        this.securityAnswerHash = securityAnswerHash;
    }

    String getUsername() {
        return username;
    }

    boolean passwordMatches(String candidateHash) {
        if (passwordHash == null || candidateHash == null) {
            return false;
        }
        return MessageDigest.isEqual(
                passwordHash.toLowerCase().getBytes(StandardCharsets.US_ASCII),
                candidateHash.toLowerCase().getBytes(StandardCharsets.US_ASCII)
        );
    }

    AccountProfile toProfile() {
        return new AccountProfile(
                username,
                nickname,
                email,
                gender,
                progress,
                gamesPlayed,
                coins,
                gems,
                highestMewPoint,
                completedLevelCount,
                latestCompletedChapter,
                latestCompletedLevel,
                completedDailyQuests,
                completedNonDailyQuests,
                completedMiniGames,
                plantFood,
                scoredGamePlayed,
                gameData);
    }

    ServerAccountRecord withProfile(AccountProfile profile, String updatedPasswordHash) {
        ServerAccountRecord updated = new ServerAccountRecord(
                profile.getUsername(),
                updatedPasswordHash,
                profile.getNickname(),
                profile.getEmail(),
                profile.getGender(),
                securityQuestion,
                securityAnswerHash);
        updated.progress = profile.getProgress();
        updated.gamesPlayed = profile.getGamesPlayed();
        updated.coins = profile.getCoins();
        updated.gems = profile.getGems();
        updated.highestMewPoint = this.highestMewPoint;
        updated.scoredGamePlayed = this.scoredGamePlayed;
        updated.completedLevelCount = profile.getCompletedLevelCount();
        updated.latestCompletedChapter = profile.getLatestCompletedChapter();
        updated.latestCompletedLevel = profile.getLatestCompletedLevel();
        updated.completedDailyQuests = profile.getCompletedDailyQuests();
        updated.completedNonDailyQuests = profile.getCompletedNonDailyQuests();
        updated.completedMiniGames = profile.getCompletedMiniGames();
        updated.plantFood = profile.getPlantFood();
        updated.gameData = profile.getGameData();
        return updated;
    }

    /** Called only by SUBMIT_SCORED_GAME_RESULT. The stored score only ever moves upward. */
    ServerAccountRecord withScoredGameResult(int newScore) {
        ServerAccountRecord updated = new ServerAccountRecord(
                username, passwordHash, nickname, email, gender,
                securityQuestion, securityAnswerHash);
        updated.progress = progress;
        updated.gamesPlayed = gamesPlayed;
        updated.coins = coins;
        updated.gems = gems;
        updated.completedLevelCount = completedLevelCount;
        updated.latestCompletedChapter = latestCompletedChapter;
        updated.latestCompletedLevel = latestCompletedLevel;
        updated.completedDailyQuests = completedDailyQuests;
        updated.completedNonDailyQuests = completedNonDailyQuests;
        updated.completedMiniGames = completedMiniGames;
        updated.plantFood = plantFood;
        updated.gameData = gameData;
        updated.scoredGamePlayed = true;
        updated.highestMewPoint = Math.max(this.highestMewPoint, newScore);
        return updated;
    }
}
