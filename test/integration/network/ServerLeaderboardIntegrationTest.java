package integration.network;

import network.client.AccountClient;
import network.client.ClientConfig;
import network.client.GameClient;
import network.protocol.account.AccountProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import server.GameServer;
import server.ServerConfig;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerLeaderboardIntegrationTest {
    private static final String PASSWORD_HASH = "a".repeat(64);

    @TempDir
    Path temporaryDirectory;

    @Test
    void leaderboardContainsEveryServerAccountAndLatestProgress() throws Exception {
        try (GameServer server = new GameServer(new ServerConfig(
                "127.0.0.1", 0, 8,
                temporaryDirectory.resolve("leaderboard-accounts.json")))) {
            server.start();
            try (GameClient firstTransport = clientFor(server, "leaderboard-first");
                 GameClient secondTransport = clientFor(server, "leaderboard-second")) {
                AccountClient first = new AccountClient(firstTransport);
                AccountClient second = new AccountClient(secondTransport);
                registerAndLogin(first, "alpha");
                registerAndLogin(second, "beta");

                AccountProfile beta = new AccountProfile(
                        "beta", "beta-nickname", "beta@example.com", "male",
                        12, 5, 440, 9, 0, 8, 2, 4, 3, 6, 2, 1);
                second.updateProfile(beta, PASSWORD_HASH)
                        .get(3, TimeUnit.SECONDS);

                List<AccountProfile> profiles = first.getLeaderboard()
                        .get(3, TimeUnit.SECONDS);
                assertEquals(2, profiles.size());
                assertTrue(profiles.stream().anyMatch(profile ->
                        "alpha".equals(profile.getUsername())));
                AccountProfile savedBeta = profiles.stream()
                        .filter(profile -> "beta".equals(profile.getUsername()))
                        .findFirst().orElseThrow();
                assertEquals(440, savedBeta.getCoins());
                assertEquals(9, savedBeta.getGems());
                assertEquals(2, savedBeta.getCompletedMiniGames());
            }
        }
    }

    private GameClient clientFor(GameServer server, String name) {
        return new GameClient(new ClientConfig(
                "127.0.0.1", server.getPort(), 2_000, 2_000, name));
    }

    private void registerAndLogin(AccountClient accounts, String username)
            throws Exception {
        accounts.register(
                username,
                PASSWORD_HASH,
                username + "-nickname",
                username + "@example.com",
                "male",
                "First teacher?",
                "c".repeat(64)
        ).get(3, TimeUnit.SECONDS);
        accounts.login(username, PASSWORD_HASH).get(3, TimeUnit.SECONDS);
    }
}
