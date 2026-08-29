package network.client;

import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import server.GameServer;
import server.ServerConfig;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameClientIntegrationTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void asynchronousClientConnectsAndCorrelatesConcurrentRequests() throws Exception {
        ServerConfig serverConfig = new ServerConfig(
                "127.0.0.1",
                0,
                8,
                temporaryDirectory.resolve("accounts.json")
        );
        try (GameServer server = new GameServer(serverConfig)) {
            server.start();
            ClientConfig clientConfig = new ClientConfig(
                    "127.0.0.1", server.getPort(), 2_000, 2_000, "client-test");
            try (GameClient client = new GameClient(clientConfig)) {
                client.connectAsync().get(2, TimeUnit.SECONDS);
                assertEquals(ConnectionState.CONNECTED, client.getState());

                List<CompletableFuture<NetworkMessage>> requests = new ArrayList<>();
                for (int index = 0; index < 20; index++) {
                    JsonObject payload = new JsonObject();
                    payload.addProperty("sequence", index);
                    requests.add(client.request(ProtocolAction.PING, payload));
                }
                CompletableFuture.allOf(
                        requests.toArray(new CompletableFuture<?>[0]))
                        .get(3, TimeUnit.SECONDS);

                for (CompletableFuture<NetworkMessage> request : requests) {
                    assertTrue(request.get().getSuccess());
                }
            }
        }
    }
}
