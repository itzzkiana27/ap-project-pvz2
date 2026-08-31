package service.online;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import model.News;
import model.Result;
import model.Store;
import model.enums.MenuName;
import model.enums.PlantType;
import model.miniGame.GreenHouse;
import model.miniGame.MiniGameProgress;
import model.user.Collection;
import model.user.DailyShopState;
import model.user.Settings;
import model.user.User;
import model.utility.QuestProgress;
import network.client.AccountClient;
import network.protocol.account.AccountProfile;
import service.PasswordService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Bridges asynchronous server account data into the existing game model. */
public final class OnlineAccountService {
    private static final Gson GSON = new Gson();

    private final AccountClient accounts;
    private final PasswordService passwords;

    public OnlineAccountService(AccountClient accounts, PasswordService passwords) {
        if (accounts == null || passwords == null) {
            throw new IllegalArgumentException("Account client and password service are required.");
        }
        this.accounts = accounts;
        this.passwords = passwords;
    }

    public CompletableFuture<Result<String>> register(User pending) {
        if (pending == null) {
            return CompletableFuture.completedFuture(
                    failed("There is no pending registration."));
        }
        return accounts.register(
                pending.getUsername(),
                pending.getHashOfPassword(),
                pending.getNickname(),
                pending.getEmail(),
                pending.getGender(),
                pending.getQuestion(),
                passwords.store(pending.getAnswerToQuestion())
        ).handle((username, failure) -> {
            if (failure != null) {
                return failed(message(failure));
            }
            Result<String> result = new Result<>();
            result.setStatus(true);
            result.setData(username);
            result.appendToMessage(
                    "Your account was saved on the server. You can now log in.");
            return result;
        });
    }

    public CompletableFuture<Result<String>> checkUsername(String username) {
        if (username == null || username.isBlank()) {
            return CompletableFuture.completedFuture(
                    failed("Username is required."));
        }
        return accounts.usernameAvailable(username.trim())
                .handle((available, failure) -> {
                    if (failure != null) {
                        return failed(message(failure));
                    }
                    if (!available) {
                        return failed("Username is already taken.");
                    }
                    Result<String> result = new Result<>();
                    result.setStatus(true);
                    result.setData(username.trim());
                    result.appendToMessage("Username is available.");
                    return result;
                });
    }

    public CompletableFuture<Result<String>> login(
            String username,
            String rawPassword,
            boolean stayLoggedIn
    ) {
        if (username == null || username.isBlank()
                || rawPassword == null || rawPassword.isBlank()) {
            return CompletableFuture.completedFuture(
                    failed("Username and password are required."));
        }
        return accounts.login(username.trim(), passwords.store(rawPassword))
                .handle((profile, failure) -> {
                    if (failure != null) {
                        return failed(message(failure));
                    }
                    User user = toUser(profile);
                    user.setHashOfPassword(passwords.store(rawPassword));
                    user.setStayLoggedIn(stayLoggedIn);
                    ArrayList<User> currentDeviceCache = new ArrayList<>();
                    currentDeviceCache.add(user);
                    Store.setUsers(currentDeviceCache);
                    Store.setLoggedInUser(user);
                    Store.setCurrentMenu(MenuName.MAIN);

                    Result<String> result = new Result<>();
                    result.setStatus(true);
                    result.setData(user.getUsername());
                    result.appendToMessage("Welcome " + user.getNickname());
                    return result;
                });
    }

    /** Sends the latest local account summary to the authenticated server account. */
    public CompletableFuture<AccountProfile> sync(User user) {
        if (user == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("User is required."));
        }
        return updateProfile(
                user,
                user.getUsername(),
                user.getNickname(),
                user.getEmail(),
                user.getHashOfPassword()
        );
    }

    /**
     * Sends a candidate account edit without mutating the local {@link User}.
     * The caller applies the returned server snapshot only after the server has
     * accepted and persisted the change.
     */
    public CompletableFuture<AccountProfile> updateProfile(
            User user,
            String username,
            String nickname,
            String email,
            String passwordHash
    ) {
        if (user == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("User is required."));
        }
        AccountProfile candidate = profileFrom(
                user, username, nickname, email);
        return accounts.updateProfile(candidate, passwordHash);
    }

    /** Applies a profile that the account server has already accepted. */
    public void applyServerProfile(
            User user,
            AccountProfile profile,
            String passwordHash
    ) {
        if (user == null || profile == null) {
            throw new IllegalArgumentException(
                    "User and server profile are required.");
        }
        applyProfile(user, profile);
        if (passwordHash != null && !passwordHash.isBlank()) {
            user.setHashOfPassword(passwordHash);
        }
    }

    private AccountProfile profileFrom(
            User user, String username, String nickname, String email
    ) {
        return new AccountProfile(
                username,
                nickname,
                email,
                user.getGender(),
                user.getProgress(),
                user.getGamesPlayed(),
                user.getCoins(),
                user.getGems(),
                user.getHighestMewPoint(),
                user.getCompletedLevelCount(),
                user.getLatestCompletedChapter(),
                user.getLatestCompletedLevel(),
                user.getCompletedDailyQuests(),
                user.getCompletedNonDailyQuests(),
                user.getCompletedMiniGames(),
                user.getPlantFood(),
                GSON.toJsonTree(UserGameData.from(user)).getAsJsonObject()
        );
    }

    private User toUser(AccountProfile profile) {
        User user = new User();
        applyProfile(user, profile);
        return user;
    }

    private void applyProfile(User user, AccountProfile profile) {
        user.setUsername(profile.getUsername());
        user.setNickname(profile.getNickname());
        user.setEmail(profile.getEmail());
        user.setGender(profile.getGender());
        user.setProgress(profile.getProgress());
        user.setGamesPlayed(profile.getGamesPlayed());
        user.setCoins(profile.getCoins());
        user.setGems(profile.getGems());
        user.setHighestMewPoint(profile.getHighestMewPoint());
        user.setCompletedLevelCount(profile.getCompletedLevelCount());
        user.setLatestCompletedChapter(profile.getLatestCompletedChapter());
        user.setLatestCompletedLevel(profile.getLatestCompletedLevel());
        user.setCompletedDailyQuests(profile.getCompletedDailyQuests());
        user.setCompletedNonDailyQuests(profile.getCompletedNonDailyQuests());
        user.setCompletedMiniGames(profile.getCompletedMiniGames());
        user.setPlantFood(profile.getPlantFood());
        JsonObject gameData = profile.getGameData();
        if (!gameData.entrySet().isEmpty()) {
            UserGameData restored = GSON.fromJson(gameData, UserGameData.class);
            if (restored != null) restored.applyTo(user);
        }
        user.applyDefaults();
        ensureStarterPlant(user, PlantType.SUNFLOWER);
        ensureStarterPlant(user, PlantType.PEASHOOTER);
        ensureStarterPlant(user, PlantType.WALL_NUT);
    }

    /**
     * Fresh server profiles have no game-data collection yet, while returning
     * profiles already contain these cards.  Restoration must support both
     * cases: calling purchasePlant unconditionally made every second login fail
     * with "Plant is already purchased" after the first profile sync.
     */
    private void ensureStarterPlant(User user, PlantType type) {
        if (!user.getCollection().hasPlant(type)) {
            user.getCollection().purchasePlant(type);
        }
    }

    /** Password-free projection of every remaining persistent gameplay field. */
    private static final class UserGameData {
        private Collection collection;
        private ArrayList<PlantType> upgradedPlants;
        private Settings settings;
        private GreenHouse greenHouse;
        private Set<Integer> unlockedChapters;
        private Map<Integer, Set<Integer>> unlockedLevels;
        private Map<PlantType, Integer> plantBoosts;
        private Map<String, Integer> inventory;
        private Map<String, QuestProgress> questProgress;
        private Map<String, MiniGameProgress> miniGameProgress;
        private ArrayList<News> news;
        private DailyShopState dailyShop;

        private static UserGameData from(User user) {
            UserGameData data = new UserGameData();
            data.collection = user.getCollection();
            data.upgradedPlants = new ArrayList<>(user.getUpgradedPlants());
            data.settings = user.getSettings();
            data.greenHouse = user.getGreenHouse();
            data.unlockedChapters = new LinkedHashSet<>(user.getUnlockedChapters());
            data.unlockedLevels = new LinkedHashMap<>(user.getUnlockedLevels());
            data.plantBoosts = new LinkedHashMap<>(user.getPlantBoosts());
            data.inventory = new LinkedHashMap<>(user.getInventory());
            data.questProgress = new LinkedHashMap<>(user.getQuestProgress());
            data.miniGameProgress = new LinkedHashMap<>(user.getMiniGameProgress());
            data.news = new ArrayList<>(user.getNewsList());
            data.dailyShop = user.getDailyShop();
            return data;
        }

        private void applyTo(User user) {
            if (collection != null) user.setCollection(collection);
            if (upgradedPlants != null) user.setUpgradedPlants(upgradedPlants);
            if (settings != null) user.setSettings(settings);
            if (greenHouse != null) user.setGreenHouse(greenHouse);
            replace(user.getUnlockedChapters(), unlockedChapters);
            replace(user.getUnlockedLevels(), unlockedLevels);
            replace(user.getPlantBoosts(), plantBoosts);
            replace(user.getInventory(), inventory);
            replace(user.getQuestProgress(), questProgress);
            replace(user.getMiniGameProgress(), miniGameProgress);
            if (news != null) {
                user.getNewsList().clear();
                user.getNewsList().addAll(news);
            }
            if (dailyShop != null) user.setDailyShop(dailyShop);
        }

        private static <K, V> void replace(Map<K, V> target, Map<K, V> source) {
            if (source == null) return;
            target.clear();
            target.putAll(source);
        }

        private static <T> void replace(Set<T> target, Set<T> source) {
            if (source == null) return;
            target.clear();
            target.addAll(source);
        }
    }

    private Result<String> failed(String message) {
        Result<String> result = new Result<>();
        result.appendToMessage(message);
        return result;
    }

    private String message(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String detail = cause.getMessage();
        return detail == null || detail.isBlank()
                ? "Could not reach the account server." : detail;
    }
}
