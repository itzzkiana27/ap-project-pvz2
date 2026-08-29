package server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

/** Command-line entry point for the headless multiplayer server. */
public final class ServerMain {
    private ServerMain() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        ServerConfig config = parseArguments(args);
        GameServer server = new GameServer(config);
        CountDownLatch stopped = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.close();
            stopped.countDown();
        }, "pvz-server-shutdown"));

        server.start();
        System.out.println("PVZ2 Phase 3 server listening on "
                + config.getHost() + ":" + server.getPort());
        stopped.await();
    }

    static ServerConfig parseArguments(String[] args) {
        String host = ServerConfig.DEFAULT_HOST;
        int port = ServerConfig.DEFAULT_PORT;
        int maxClients = ServerConfig.DEFAULT_MAX_CLIENTS;
        Path accountFile = ServerConfig.DEFAULT_ACCOUNT_FILE;

        for (int index = 0; args != null && index < args.length; index++) {
            String argument = args[index];
            if ("--host".equals(argument) && index + 1 < args.length) {
                host = args[++index];
            } else if ("--port".equals(argument) && index + 1 < args.length) {
                port = parseInteger("port", args[++index]);
            } else if ("--max-clients".equals(argument) && index + 1 < args.length) {
                maxClients = parseInteger("max-clients", args[++index]);
            } else if ("--data".equals(argument) && index + 1 < args.length) {
                accountFile = Path.of(args[++index]);
            } else if (argument != null && argument.startsWith("--host=")) {
                host = argument.substring("--host=".length());
            } else if (argument != null && argument.startsWith("--port=")) {
                port = parseInteger("port", argument.substring("--port=".length()));
            } else if (argument != null && argument.startsWith("--max-clients=")) {
                maxClients = parseInteger(
                        "max-clients",
                        argument.substring("--max-clients=".length())
                );
            } else if (argument != null && argument.startsWith("--data=")) {
                accountFile = Path.of(argument.substring("--data=".length()));
            } else {
                throw new IllegalArgumentException("Unknown server argument: " + argument);
            }
        }
        return new ServerConfig(host, port, maxClients, accountFile);
    }

    private static int parseInteger(String name, String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "Server " + name + " must be a number: " + value,
                    exception
            );
        }
    }
}
