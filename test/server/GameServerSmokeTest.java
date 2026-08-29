package server;

import com.google.gson.JsonObject;
import network.protocol.MessageType;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolCodec;
import network.protocol.ProtocolErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameServerSmokeTest {
    private static final long FIXED_TIME = 1_750_000_000_000L;

    private final ProtocolCodec codec = new ProtocolCodec();

    @TempDir
    Path temporaryDirectory;

    @Test
    void clientMustHandshakeBeforePingAndCanThenUseServer() throws Exception {
        Clock clock = Clock.fixed(
                Instant.ofEpochMilli(FIXED_TIME), ZoneOffset.UTC);
        ServerConfig config = new ServerConfig(
                "127.0.0.1",
                0,
                4,
                temporaryDirectory.resolve("accounts-one.json")
        );

        try (GameServer server = new GameServer(config, clock)) {
            server.start();
            assertTrue(server.isRunning());
            assertTrue(server.getPort() > 0);

            try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                socket.setSoTimeout(2_000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.UTF_8));
                BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                        socket.getOutputStream(), StandardCharsets.UTF_8));

                NetworkMessage earlyPing = exchange(
                        writer, reader, NetworkMessage.request(
                                ProtocolAction.PING, new JsonObject()));
                assertFalse(earlyPing.getSuccess());
                assertEquals(
                        ProtocolErrorCode.INVALID_MESSAGE.name(),
                        earlyPing.getErrorCode()
                );

                JsonObject helloPayload = new JsonObject();
                helloPayload.addProperty("clientName", "integration-test");
                NetworkMessage hello = exchange(
                        writer, reader, NetworkMessage.request(
                                ProtocolAction.HELLO, helloPayload));

                assertEquals(MessageType.RESPONSE, hello.getType());
                assertTrue(hello.getSuccess());
                assertNotNull(hello.getPayload().get("connectionId").getAsString());
                assertEquals(1, hello.getPayload().get("connectedClients").getAsInt());

                NetworkMessage ping = exchange(
                        writer, reader, NetworkMessage.request(
                                ProtocolAction.PING, new JsonObject()));
                assertTrue(ping.getSuccess());
                assertEquals(
                        FIXED_TIME,
                        ping.getPayload().get("serverTimeEpochMillis").getAsLong()
                );
            }
        }
    }

    @Test
    void malformedInputReturnsProtocolErrorWithoutKillingConnection() throws Exception {
        try (GameServer server = new GameServer(
                new ServerConfig(
                        "127.0.0.1",
                        0,
                        2,
                        temporaryDirectory.resolve("accounts-two.json")
                ))) {
            server.start();

            try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
                socket.setSoTimeout(2_000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.UTF_8));
                BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                        socket.getOutputStream(), StandardCharsets.UTF_8));

                writer.write("{broken-json}");
                writer.newLine();
                writer.flush();

                NetworkMessage error = codec.decode(reader.readLine());
                assertEquals(MessageType.EVENT, error.getType());
                assertEquals(ProtocolAction.PROTOCOL_ERROR, error.getAction());
                assertEquals(
                        ProtocolErrorCode.MALFORMED_JSON.name(),
                        error.getErrorCode()
                );

                NetworkMessage hello = exchange(
                        writer, reader, NetworkMessage.request(
                                ProtocolAction.HELLO, new JsonObject()));
                assertTrue(hello.getSuccess());
            }
        }
    }

    private NetworkMessage exchange(
            BufferedWriter writer,
            BufferedReader reader,
            NetworkMessage request
    ) throws Exception {
        writer.write(codec.encode(request));
        writer.newLine();
        writer.flush();
        return codec.decode(reader.readLine());
    }
}
