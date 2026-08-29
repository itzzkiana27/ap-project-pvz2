package integration.network;

import network.client.AccountClient;
import network.client.ClientConfig;
import network.client.GameClient;
import network.client.MatchmakingClient;
import network.client.ServerResponseException;
import network.protocol.ProtocolErrorCode;
import network.protocol.matchmaking.MatchAssignment;
import network.protocol.matchmaking.MatchInvite;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import server.GameServer;
import server.ServerConfig;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchmakingNetworkIntegrationTest {
    private static final String PASSWORD_HASH = "a".repeat(64);

    @TempDir
    Path temporaryDirectory;

    @Test
    void directInviteValidatesPresenceAndCreatesOneSharedMatch() throws Exception {
        try (GameServer server = server("direct-accounts.json")) {
            server.start();
            try (GameClient aliceTransport = clientFor(server, "alice-client");
                 GameClient bobTransport = clientFor(server, "bob-client")) {
                AccountClient aliceAccounts = new AccountClient(aliceTransport);
                AccountClient bobAccounts = new AccountClient(bobTransport);
                registerAndLogin(aliceAccounts, "alice");
                registerAndLogin(bobAccounts, "bob");
                registerOnly(aliceAccounts, "charlie");

                MatchmakingClient alice = new MatchmakingClient(
                        aliceTransport, aliceAccounts);
                MatchmakingClient bob = new MatchmakingClient(
                        bobTransport, bobAccounts);

                // A restarted server/socket clears the token, but the active
                // client session should transparently authenticate again.
                aliceTransport.disconnect();

                assertServerError(
                        ProtocolErrorCode.ACCOUNT_NOT_FOUND,
                        () -> alice.invite("missing-user").join()
                );
                assertServerError(
                        ProtocolErrorCode.USER_OFFLINE,
                        () -> alice.invite("charlie").join()
                );

                CompletableFuture<MatchInvite> rejectedInvite = new CompletableFuture<>();
                CompletableFuture<String> declinedBy = new CompletableFuture<>();
                bob.onInvite(rejectedInvite::complete);
                alice.onInviteDeclined(declinedBy::complete);

                String rejectedId = alice.invite("bob", 2).get(3, TimeUnit.SECONDS);
                assertEquals(rejectedId,
                        rejectedInvite.get(3, TimeUnit.SECONDS).inviteId());
                assertFalse(bob.respond(rejectedId, false)
                        .get(3, TimeUnit.SECONDS).isPresent());
                assertEquals("bob", declinedBy.get(3, TimeUnit.SECONDS));

                CompletableFuture<MatchInvite> bobInvite = new CompletableFuture<>();
                CompletableFuture<MatchAssignment> aliceMatch = new CompletableFuture<>();
                CompletableFuture<MatchAssignment> bobMatch = new CompletableFuture<>();
                bob.onInvite(bobInvite::complete);
                alice.onMatchFound(aliceMatch::complete);
                bob.onMatchFound(bobMatch::complete);

                String inviteId = alice.invite("bob", 2).get(3, TimeUnit.SECONDS);
                MatchInvite received = bobInvite.get(3, TimeUnit.SECONDS);
                assertEquals(inviteId, received.inviteId());
                assertEquals("alice", received.fromUsername());
                assertEquals(2, received.levelNumber());

                Optional<MatchAssignment> accepted = bob.respond(inviteId, true)
                        .get(3, TimeUnit.SECONDS);
                assertTrue(accepted.isPresent());

                MatchAssignment aliceAssignment = aliceMatch.get(3, TimeUnit.SECONDS);
                MatchAssignment bobAssignment = bobMatch.get(3, TimeUnit.SECONDS);
                assertEquals(aliceAssignment.matchId(), bobAssignment.matchId());
                assertEquals("bob", aliceAssignment.opponentUsername());
                assertEquals("alice", bobAssignment.opponentUsername());
                assertNotEquals(aliceAssignment.role(), bobAssignment.role());
                assertEquals(2, aliceAssignment.levelNumber());
                assertEquals(2, bobAssignment.levelNumber());
            }
        }
    }

    @Test
    void randomQueueWaitsThenPairsTwoOnlineUsers() throws Exception {
        try (GameServer server = server("random-accounts.json")) {
            server.start();
            try (GameClient firstTransport = clientFor(server, "first-client");
                 GameClient secondTransport = clientFor(server, "second-client")) {
                AccountClient firstAccounts = new AccountClient(firstTransport);
                AccountClient secondAccounts = new AccountClient(secondTransport);
                registerAndLogin(firstAccounts, "first");
                registerAndLogin(secondAccounts, "second");

                MatchmakingClient first = new MatchmakingClient(
                        firstTransport, firstAccounts);
                MatchmakingClient second = new MatchmakingClient(
                        secondTransport, secondAccounts);
                CompletableFuture<MatchAssignment> firstMatch = new CompletableFuture<>();
                CompletableFuture<MatchAssignment> secondMatch = new CompletableFuture<>();
                first.onMatchFound(firstMatch::complete);
                second.onMatchFound(secondMatch::complete);

                assertFalse(first.joinRandomQueue(3).get(3, TimeUnit.SECONDS).isPresent());
                Optional<MatchAssignment> immediate = second.joinRandomQueue(3)
                        .get(3, TimeUnit.SECONDS);
                assertTrue(immediate.isPresent());

                MatchAssignment firstAssignment = firstMatch.get(3, TimeUnit.SECONDS);
                MatchAssignment secondAssignment = secondMatch.get(3, TimeUnit.SECONDS);
                assertEquals(firstAssignment.matchId(), secondAssignment.matchId());
                assertEquals("second", firstAssignment.opponentUsername());
                assertEquals("first", secondAssignment.opponentUsername());
                assertNotEquals(firstAssignment.role(), secondAssignment.role());
                assertEquals(3, firstAssignment.levelNumber());
                assertEquals(3, secondAssignment.levelNumber());
            }
        }
    }

    private GameServer server(String fileName) {
        return new GameServer(new ServerConfig(
                "127.0.0.1",
                0,
                8,
                temporaryDirectory.resolve(fileName)
        ));
    }

    private GameClient clientFor(GameServer server, String clientName) {
        return new GameClient(new ClientConfig(
                "127.0.0.1", server.getPort(), 2_000, 2_000, clientName));
    }

    private void registerAndLogin(AccountClient accounts, String username) throws Exception {
        registerOnly(accounts, username);
        accounts.login(username, PASSWORD_HASH).get(3, TimeUnit.SECONDS);
    }

    private void registerOnly(AccountClient accounts, String username) throws Exception {
        accounts.register(
                username,
                PASSWORD_HASH,
                username + "-nickname",
                username + "@example.com",
                "male",
                "First teacher?",
                "c".repeat(64)
        ).get(3, TimeUnit.SECONDS);
    }

    private void assertServerError(
            ProtocolErrorCode expected,
            Runnable operation
    ) {
        CompletionException failure = assertThrows(
                CompletionException.class, operation::run);
        ServerResponseException cause = (ServerResponseException) failure.getCause();
        assertEquals(expected.name(), cause.getErrorCode());
    }
}
