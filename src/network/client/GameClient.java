package network.client;

import com.google.gson.JsonObject;
import network.protocol.MessageType;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolAction;
import network.protocol.ProtocolCodec;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Non-blocking client transport. Socket reads, writes and connection attempts
 * never run on LibGDX's render thread.
 */
public final class GameClient implements AutoCloseable {
    private final ClientConfig config;
    private final ProtocolCodec codec = new ProtocolCodec();
    private final AtomicReference<ConnectionState> state =
            new AtomicReference<>(ConnectionState.DISCONNECTED);
    private final Map<String, CompletableFuture<NetworkMessage>> pending =
            new ConcurrentHashMap<>();
    private final Map<String, CopyOnWriteArrayList<NetworkEventListener>> listeners =
            new ConcurrentHashMap<>();
    private final ExecutorService connector = Executors.newSingleThreadExecutor(
            task -> daemonThread(task, "pvz-client-connect"));
    private final ExecutorService writerWorker = Executors.newSingleThreadExecutor(
            task -> daemonThread(task, "pvz-client-write"));
    private final ScheduledExecutorService timeoutWorker =
            Executors.newSingleThreadScheduledExecutor(
                    task -> daemonThread(task, "pvz-client-timeout"));
    private final Object lifecycleLock = new Object();

    private volatile Socket socket;
    private volatile BufferedReader reader;
    private volatile BufferedWriter writer;
    private volatile Thread readerThread;
    private volatile CompletableFuture<Void> connectionFuture;
    private volatile String authToken;

    public GameClient(ClientConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Client config is required.");
        }
        this.config = config;
    }

    public CompletableFuture<Void> connectAsync() {
        synchronized (lifecycleLock) {
            if (state.get() == ConnectionState.CONNECTED) {
                return CompletableFuture.completedFuture(null);
            }
            if (state.get() == ConnectionState.CONNECTING && connectionFuture != null) {
                return connectionFuture;
            }
            if (state.get() == ConnectionState.CLOSED) {
                return CompletableFuture.failedFuture(
                        new NetworkClientException("Network client has been closed."));
            }

            state.set(ConnectionState.CONNECTING);
            connectionFuture = new CompletableFuture<>();
            connector.execute(this::openConnection);
            return connectionFuture;
        }
    }

    public CompletableFuture<NetworkMessage> request(
            String action,
            JsonObject payload
    ) {
        if (state.get() != ConnectionState.CONNECTED) {
            return CompletableFuture.failedFuture(
                    new NetworkClientException("Not connected to the game server."));
        }
        return sendRequest(NetworkMessage.request(action, payload, authToken));
    }

    public void addEventListener(String action, NetworkEventListener listener) {
        if (action == null || action.isBlank() || listener == null) {
            throw new IllegalArgumentException("Event action and listener are required.");
        }
        listeners.computeIfAbsent(
                action, ignored -> new CopyOnWriteArrayList<>()).add(listener);
    }

    public void removeEventListener(String action, NetworkEventListener listener) {
        List<NetworkEventListener> actionListeners = listeners.get(action);
        if (actionListeners != null) {
            actionListeners.remove(listener);
        }
    }

    public ConnectionState getState() {
        return state.get();
    }

    public boolean isConnected() {
        return state.get() == ConnectionState.CONNECTED;
    }

    public String getAuthToken() {
        return authToken;
    }

    public void setAuthToken(String authToken) {
        this.authToken = authToken == null || authToken.isBlank()
                ? null : authToken;
    }

    public void disconnect() {
        disconnectInternal(new NetworkClientException("Disconnected from server."));
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (state.get() == ConnectionState.CLOSED) {
                return;
            }
            disconnectInternal(new NetworkClientException("Network client closed."));
            state.set(ConnectionState.CLOSED);
        }
        connector.shutdownNow();
        writerWorker.shutdownNow();
        timeoutWorker.shutdownNow();
        listeners.clear();
    }

    private void openConnection() {
        try {
            Socket openedSocket = new Socket();
            openedSocket.connect(
                    new InetSocketAddress(config.getHost(), config.getPort()),
                    config.getConnectTimeoutMillis()
            );
            openedSocket.setTcpNoDelay(true);
            socket = openedSocket;
            reader = new BufferedReader(new InputStreamReader(
                    openedSocket.getInputStream(), StandardCharsets.UTF_8));
            writer = new BufferedWriter(new OutputStreamWriter(
                    openedSocket.getOutputStream(), StandardCharsets.UTF_8));
            startReader();

            JsonObject helloPayload = new JsonObject();
            helloPayload.addProperty("clientName", config.getClientName());
            sendRequest(NetworkMessage.request(ProtocolAction.HELLO, helloPayload))
                    .whenComplete((response, failure) -> finishHandshake(response, failure));
        } catch (IOException exception) {
            failConnection(new NetworkClientException(
                    "Could not connect to " + config.getHost() + ':' + config.getPort(),
                    exception
            ));
        }
    }

    private CompletableFuture<NetworkMessage> sendRequest(NetworkMessage request) {
        CompletableFuture<NetworkMessage> future = new CompletableFuture<>();
        pending.put(request.getRequestId(), future);
        timeoutWorker.schedule(
                () -> timeout(request.getRequestId()),
                config.getRequestTimeoutMillis(),
                TimeUnit.MILLISECONDS
        );
        writerWorker.execute(() -> write(request, future));
        return future;
    }

    private void write(
            NetworkMessage request,
            CompletableFuture<NetworkMessage> future
    ) {
        try {
            BufferedWriter activeWriter = writer;
            if (activeWriter == null) {
                throw new IOException("Connection writer is unavailable.");
            }
            activeWriter.write(codec.encode(request));
            activeWriter.newLine();
            activeWriter.flush();
        } catch (IOException | RuntimeException exception) {
            pending.remove(request.getRequestId(), future);
            future.completeExceptionally(new NetworkClientException(
                    "Could not send request " + request.getAction() + '.',
                    exception
            ));
            disconnectInternal(exception);
        }
    }

    private void startReader() {
        readerThread = new Thread(this::readLoop, "pvz-client-read");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void readLoop() {
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                dispatch(codec.decode(line));
            }
            throw new EOFException("Server closed the connection.");
        } catch (IOException | RuntimeException exception) {
            if (state.get() != ConnectionState.CLOSED) {
                disconnectInternal(exception);
            }
        }
    }

    private void dispatch(NetworkMessage message) {
        if (message.getType() == MessageType.RESPONSE) {
            CompletableFuture<NetworkMessage> future =
                    pending.remove(message.getRequestId());
            if (future != null) {
                future.complete(message);
            }
            return;
        }
        if (message.getType() == MessageType.EVENT) {
            List<NetworkEventListener> actionListeners =
                    listeners.get(message.getAction());
            if (actionListeners != null) {
                for (NetworkEventListener listener : actionListeners) {
                    try {
                        listener.onEvent(message);
                    } catch (RuntimeException exception) {
                        System.err.println("network event listener failed: "
                                + exception.getMessage());
                    }
                }
            }
        }
    }

    private void finishHandshake(NetworkMessage response, Throwable failure) {
        if (failure != null) {
            failConnection(failure);
            return;
        }
        if (!Boolean.TRUE.equals(response.getSuccess())) {
            failConnection(new NetworkClientException(
                    "Server rejected HELLO: " + response.getErrorMessage()));
            return;
        }
        state.set(ConnectionState.CONNECTED);
        CompletableFuture<Void> future = connectionFuture;
        if (future != null) {
            future.complete(null);
        }
    }

    private void timeout(String requestId) {
        CompletableFuture<NetworkMessage> future = pending.remove(requestId);
        if (future != null) {
            future.completeExceptionally(new NetworkClientException(
                    "Server request timed out."));
        }
    }

    private void failConnection(Throwable failure) {
        CompletableFuture<Void> future = connectionFuture;
        if (future != null && !future.isDone()) {
            future.completeExceptionally(failure);
        }
        disconnectInternal(failure);
    }

    private void disconnectInternal(Throwable failure) {
        ConnectionState previousState;
        synchronized (lifecycleLock) {
            if (state.get() == ConnectionState.CLOSED) {
                return;
            }
            previousState = state.get();
            state.set(ConnectionState.DISCONNECTED);
            authToken = null;
            Socket activeSocket = socket;
            socket = null;
            reader = null;
            writer = null;
            if (activeSocket != null) {
                try {
                    activeSocket.close();
                } catch (IOException ignored) {
                    // Socket is already unusable.
                }
            }
        }
        NetworkClientException exception = failure instanceof NetworkClientException
                ? (NetworkClientException) failure
                : new NetworkClientException("Connection to server was lost.", failure);
        CompletableFuture<Void> connecting = connectionFuture;
        if (previousState == ConnectionState.CONNECTING
                && connecting != null && !connecting.isDone()) {
            connecting.completeExceptionally(exception);
        }
        for (CompletableFuture<NetworkMessage> future : pending.values()) {
            future.completeExceptionally(exception);
        }
        pending.clear();
    }

    private static Thread daemonThread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }
}
