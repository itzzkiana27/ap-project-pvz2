package integration.network;

import com.google.gson.JsonObject;
import model.Store;
import model.enums.PlantType;
import model.user.User;
import network.client.AccountClient;
import network.client.ClientConfig;
import network.client.GameClient;
import network.client.ServerResponseException;
import network.protocol.ProtocolErrorCode;
import network.protocol.account.AccountProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import server.GameServer;
import server.ServerConfig;
import service.Sha256PasswordService;
import service.online.OnlineAccountService;

import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountNetworkIntegrationTest {
    private static final String PASSWORD_HASH = "a".repeat(64);
    private static final String UPDATED_PASSWORD_HASH = "b".repeat(64);

    @TempDir
    Path temporaryDirectory;

    @Test
    void registerLoginProfileAndPersistenceWorkAcrossServerRestart() throws Exception {
        Path accountFile = temporaryDirectory.resolve("accounts.json");
        ServerConfig firstConfig = new ServerConfig(
                "127.0.0.1", 0, 8, accountFile);

        try (GameServer server = new GameServer(firstConfig)) {
            server.start();
            try (GameClient transport = clientFor(server)) {
                AccountClient accounts = new AccountClient(transport);
                assertEquals(true, accounts.usernameAvailable("amrez")
                        .get(3, TimeUnit.SECONDS));
                assertEquals("amrez", register(accounts));
                assertEquals(false, accounts.usernameAvailable("amrez")
                        .get(3, TimeUnit.SECONDS));

                CompletionException duplicate = assertThrows(
                        CompletionException.class,
                        () -> register(accounts)
                );
                ServerResponseException duplicateCause =
                        (ServerResponseException) duplicate.getCause();
                assertEquals(
                        ProtocolErrorCode.USERNAME_TAKEN.name(),
                        duplicateCause.getErrorCode()
                );

                AccountProfile profile = accounts.login("amrez", PASSWORD_HASH)
                        .get(3, TimeUnit.SECONDS);
                assertEquals("Amirreza", profile.getNickname());
                assertNotNull(transport.getAuthToken());
                assertEquals(
                        "amrez",
                        accounts.getProfile().get(3, TimeUnit.SECONDS).getUsername()
                );

                JsonObject gameData = new JsonObject();
                JsonObject inventory = new JsonObject();
                inventory.addProperty("plant-food", 2);
                inventory.addProperty("fertilizer", 4);
                gameData.add("inventory", inventory);
                AccountProfile updated = new AccountProfile(
                        "amrez-renamed",
                        "Amirreza Updated",
                        "updated@example.com",
                        "male",
                        17,
                        9,
                        850,
                        23,
                        0,
                        14,
                        3,
                        4,
                        6,
                        8,
                        5,
                        2,
                        gameData
                );
                AccountProfile saved = accounts.updateProfile(
                                updated, UPDATED_PASSWORD_HASH)
                        .get(3, TimeUnit.SECONDS);
                assertEquals("amrez-renamed", saved.getUsername());
                assertEquals(850, saved.getCoins());
                assertEquals(23, saved.getGems());
            }
        }

        ServerConfig restartedConfig = new ServerConfig(
                "127.0.0.1", 0, 8, accountFile);
        try (GameServer restarted = new GameServer(restartedConfig)) {
            restarted.start();
            try (GameClient transport = clientFor(restarted)) {
                AccountProfile profile = new AccountClient(transport)
                        .login("amrez-renamed", UPDATED_PASSWORD_HASH)
                        .get(3, TimeUnit.SECONDS);
                assertEquals("amrez-renamed", profile.getUsername());
                assertEquals("Amirreza Updated", profile.getNickname());
                assertEquals("updated@example.com", profile.getEmail());
                assertEquals(17, profile.getProgress());
                assertEquals(9, profile.getGamesPlayed());
                assertEquals(850, profile.getCoins());
                assertEquals(23, profile.getGems());
                assertEquals(14, profile.getCompletedLevelCount());
                assertEquals(5, profile.getCompletedMiniGames());
                assertEquals(2, profile.getPlantFood());
                assertEquals(
                        4,
                        profile.getGameData().getAsJsonObject("inventory")
                                .get("fertilizer").getAsInt()
                );
            }
        }
    }

    @Test
    void validLoginCanSwitchUsersEvenIfLogoutResponseWasStillInFlight() throws Exception {
        Path accountFile = temporaryDirectory.resolve("switch-accounts.json");
        try (GameServer server = new GameServer(new ServerConfig(
                "127.0.0.1", 0, 8, accountFile))) {
            server.start();
            try (GameClient transport = clientFor(server)) {
                AccountClient accounts = new AccountClient(transport);
                registerAs(accounts, "first", "First");
                registerAs(accounts, "second", "Second");

                assertEquals("first", accounts.login("first", PASSWORD_HASH)
                        .get(3, TimeUnit.SECONDS).getUsername());
                assertEquals("second", accounts.login("second", PASSWORD_HASH)
                        .get(3, TimeUnit.SECONDS).getUsername());
                assertEquals("second", accounts.getProfile()
                        .get(3, TimeUnit.SECONDS).getUsername());
            }
        }
    }

    @Test
    void savedStarterCollectionCanBeRestoredAfterServerRestart() throws Exception {
        Path accountFile = temporaryDirectory.resolve("restored-game-data.json");
        Sha256PasswordService passwords = new Sha256PasswordService();
        String rawPassword = "StrongPassword1!";

        try (GameServer server = new GameServer(new ServerConfig(
                "127.0.0.1", 0, 8, accountFile))) {
            server.start();
            try (GameClient transport = clientFor(server)) {
                AccountClient accounts = new AccountClient(transport);
                accounts.register(
                        "returning-player",
                        passwords.store(rawPassword),
                        "Returning Player",
                        "returning@example.com",
                        "male",
                        "First teacher?",
                        "c".repeat(64)
                ).get(3, TimeUnit.SECONDS);

                OnlineAccountService online = new OnlineAccountService(
                        accounts, passwords);
                assertTrue(online.login("returning-player", rawPassword, false)
                        .get(3, TimeUnit.SECONDS).getStatus());
                online.sync(Store.getLoggedInUser()).get(3, TimeUnit.SECONDS);
            }
        }

        Store.setUsers(new java.util.ArrayList<>());
        Store.setLoggedInUser(null);
        try (GameServer restarted = new GameServer(new ServerConfig(
                "127.0.0.1", 0, 8, accountFile))) {
            restarted.start();
            try (GameClient transport = clientFor(restarted)) {
                OnlineAccountService online = new OnlineAccountService(
                        new AccountClient(transport), passwords);
                assertTrue(online.login("returning-player", rawPassword, false)
                        .get(3, TimeUnit.SECONDS).getStatus());
                User restored = Store.getLoggedInUser();
                assertNotNull(restored);
                assertTrue(restored.getCollection().hasPlant(PlantType.SUNFLOWER));
                assertTrue(restored.getCollection().hasPlant(PlantType.PEASHOOTER));
                assertTrue(restored.getCollection().hasPlant(PlantType.WALL_NUT));
            }
        } finally {
            Store.setUsers(new java.util.ArrayList<>());
            Store.setLoggedInUser(null);
        }
    }

    private GameClient clientFor(GameServer server) {
        return new GameClient(new ClientConfig(
                "127.0.0.1", server.getPort(), 2_000, 2_000, "account-test"));
    }

    private String register(AccountClient accounts) {
        return accounts.register(
                "amrez",
                PASSWORD_HASH,
                "Amirreza",
                "amir@example.com",
                "male",
                "First teacher?",
                "c".repeat(64)
        ).join();
    }

    private void registerAs(AccountClient accounts, String username, String nickname) {
        accounts.register(
                username,
                PASSWORD_HASH,
                nickname,
                username + "@example.com",
                "male",
                "First teacher?",
                "c".repeat(64)
        ).join();
    }
}
