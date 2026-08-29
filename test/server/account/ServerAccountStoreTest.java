package server.account;

import network.protocol.account.AccountProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerAccountStoreTest {
    private static final String PASSWORD_HASH = "a".repeat(64);

    @TempDir
    Path temporaryDirectory;

    @Test
    void accountIsAtomicUniqueAndSurvivesStoreRestart() {
        Path accountFile = temporaryDirectory.resolve("server-accounts.json");
        ServerAccountStore first = new ServerAccountStore(accountFile);

        assertTrue(register(first, "amrez"));
        assertFalse(register(first, "amrez"));
        assertEquals(1, first.size());
        assertNull(first.authenticate("amrez", "b".repeat(64)));

        ServerAccountStore reloaded = new ServerAccountStore(accountFile);
        AccountProfile profile = reloaded.authenticate("amrez", PASSWORD_HASH);
        assertNotNull(profile);
        assertEquals("amrez", profile.getUsername());
        assertEquals("Amirreza", profile.getNickname());
        assertEquals(1, reloaded.size());

        AccountProfile updated = new AccountProfile(
                "amrez-new", "Amirreza New", "new@example.com", "male",
                7, 4, 600, 18, 0, 5, 2, 3, 1, 2, 3, 4);
        assertEquals(
                ServerAccountStore.UpdateStatus.SUCCESS,
                reloaded.updateProfile("amrez", updated, "b".repeat(64))
        );
        ServerAccountStore updatedStore = new ServerAccountStore(accountFile);
        assertNull(updatedStore.authenticate("amrez", PASSWORD_HASH));
        AccountProfile persisted = updatedStore.authenticate(
                "amrez-new", "b".repeat(64));
        assertNotNull(persisted);
        assertEquals(600, persisted.getCoins());
        assertEquals(18, persisted.getGems());
    }

    private boolean register(ServerAccountStore store, String username) {
        return store.register(
                username,
                PASSWORD_HASH,
                "Amirreza",
                "amir@example.com",
                "male",
                "First teacher?",
                "c".repeat(64)
        );
    }
}
