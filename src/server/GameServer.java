package server;

import com.google.gson.JsonObject;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolCodec;
import network.protocol.ProtocolErrorCode;
import server.account.AccountRequestHandlers;
import server.account.ServerAccountStore;
import server.match.NetworkMatchService;
import server.matchmaking.MatchmakingService;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Headless Phase 3 TCP server with one worker per connected client. */
public final class GameServer implements AutoCloseable {
    private final ServerConfig config;
    private final ConnectionRegistry connections;
    private final ServerRequestRouter router;
    private final ProtocolCodec codec = new ProtocolCodec();
    private final ExecutorService clientWorkers;
    private final ServerAccountStore accountStore;
    private final MatchmakingService matchmakingService;
    private final NetworkMatchService networkMatchService;
    private final AtomicBoolean running = new AtomicBoolean();

    private volatile ServerSocket serverSocket;
    private volatile Thread acceptThread;

    public GameServer(ServerConfig config) {
        this(config, Clock.systemUTC());
    }

    GameServer(ServerConfig config, Clock clock) {
        if (config == null || clock == null) {
            throw new IllegalArgumentException("Server config and clock are required.");
        }
        this.config = config;
        connections = new ConnectionRegistry(config.getMaxClients());
        router = new ServerRequestRouter(connections, clock);
        accountStore = new ServerAccountStore(config.getAccountFile());
        networkMatchService = new NetworkMatchService(connections, clock);
        networkMatchService.registerWith(router);
        matchmakingService = new MatchmakingService(
                accountStore, connections, clock, networkMatchService);
        networkMatchService.setMatchClosedListener(matchmakingService::onMatchClosed);
        matchmakingService.registerWith(router);
        connections.addDisconnectListener(matchmakingService::onDisconnected);
        new AccountRequestHandlers(
                accountStore,
                matchmakingService::onAuthenticationCleared
        ).registerWith(router);
        clientWorkers = Executors.newFixedThreadPool(
                config.getMaxClients(), namedThreads("pvz-client-"));
    }

    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }
        ServerSocket listeningSocket = new ServerSocket();
        listeningSocket.setReuseAddress(true);
        listeningSocket.bind(new InetSocketAddress(config.getHost(), config.getPort()));
        serverSocket = listeningSocket;
        running.set(true);

        acceptThread = new Thread(this::acceptLoop, "pvz-server-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getPort() {
        ServerSocket listeningSocket = serverSocket;
        return listeningSocket == null ? -1 : listeningSocket.getLocalPort();
    }

    public int getConnectionCount() {
        return connections.size();
    }

    public ServerRequestRouter getRouter() {
        return router;
    }

    public ServerAccountStore getAccountStore() {
        return accountStore;
    }

    @Override
    public synchronized void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("reason", "Server is shutting down.");
        connections.broadcast(NetworkMessage.event(
                ProtocolAction.SERVER_SHUTDOWN, payload));

        ServerSocket listeningSocket = serverSocket;
        if (listeningSocket != null) {
            try {
                listeningSocket.close();
            } catch (IOException ignored) {
                // The accept loop will terminate once the socket is closed.
            }
        }
        connections.closeAll();
        networkMatchService.close();
        clientWorkers.shutdownNow();
        try {
            clientWorkers.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                ClientSession client = new ClientSession(
                        socket, router, connections, codec);
                if (!connections.register(client)) {
                    client.send(NetworkMessage.protocolErrorEvent(
                            ProtocolErrorCode.INTERNAL_ERROR,
                            "Server connection limit reached."
                    ));
                    client.close();
                    continue;
                }
                try {
                    clientWorkers.execute(client);
                } catch (RejectedExecutionException exception) {
                    client.close();
                    if (running.get()) {
                        System.err.println("client worker rejected a connection.");
                    }
                }
            } catch (SocketException exception) {
                if (running.get()) {
                    System.err.println("server socket failed: " + exception.getMessage());
                }
            } catch (IOException exception) {
                if (running.get()) {
                    System.err.println("could not accept client: " + exception.getMessage());
                }
            }
        }
    }

    private static ThreadFactory namedThreads(String prefix) {
        AtomicInteger number = new AtomicInteger();
        return task -> {
            Thread thread = new Thread(task, prefix + number.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
