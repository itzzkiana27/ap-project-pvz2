package server;

import network.protocol.MessageType;
import network.protocol.NetworkMessage;
import network.protocol.ProtocolCodec;
import network.protocol.ProtocolErrorCode;
import network.protocol.ProtocolException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** One connected socket, its handshake state and its serialized writer. */
public final class ClientSession implements Runnable, AutoCloseable {
    private final String connectionId = UUID.randomUUID().toString();
    private final Socket socket;
    private final ServerRequestRouter router;
    private final ConnectionRegistry connections;
    private final ProtocolCodec codec;
    private final BufferedReader reader;
    private final BufferedWriter writer;
    private final AtomicBoolean closed = new AtomicBoolean();

    private volatile boolean handshakeComplete;
    private volatile String clientName = "unknown-client";
    private volatile String authenticatedUsername;
    private volatile String authToken;

    public ClientSession(
            Socket socket,
            ServerRequestRouter router,
            ConnectionRegistry connections,
            ProtocolCodec codec
    ) throws IOException {
        if (socket == null || router == null || connections == null || codec == null) {
            throw new IllegalArgumentException("Client session dependencies are required.");
        }
        this.socket = socket;
        this.router = router;
        this.connections = connections;
        this.codec = codec;
        reader = new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.UTF_8));
        writer = new BufferedWriter(new OutputStreamWriter(
                socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public void run() {
        try {
            String line;
            while (!closed.get() && (line = reader.readLine()) != null) {
                process(line);
            }
        } catch (IOException exception) {
            if (!closed.get()) {
                System.err.println("client " + connectionId
                        + " disconnected: " + exception.getMessage());
            }
        } finally {
            close();
        }
    }

    public synchronized boolean send(NetworkMessage message) {
        if (closed.get()) {
            return false;
        }
        try {
            writer.write(codec.encode(message));
            writer.newLine();
            writer.flush();
            return true;
        } catch (IOException | ProtocolException exception) {
            close();
            return false;
        }
    }

    public String getConnectionId() {
        return connectionId;
    }

    public String getClientName() {
        return clientName;
    }

    public void setClientName(String clientName) {
        if (clientName != null && !clientName.isBlank()) {
            this.clientName = clientName.trim();
        }
    }

    public boolean isHandshakeComplete() {
        return handshakeComplete;
    }

    public void completeHandshake() {
        handshakeComplete = true;
    }

    public void authenticate(String username, String token) {
        if (username == null || username.isBlank() || token == null || token.isBlank()) {
            throw new IllegalArgumentException("Username and authentication token are required.");
        }
        authenticatedUsername = username;
        authToken = token;
    }

    public boolean isAuthorized(String candidateToken) {
        return authenticatedUsername != null
                && authToken != null
                && authToken.equals(candidateToken);
    }

    public String getAuthenticatedUsername() {
        return authenticatedUsername;
    }

    public void clearAuthentication() {
        authenticatedUsername = null;
        authToken = null;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        connections.remove(this);
        clearAuthentication();
        try {
            socket.close();
        } catch (IOException ignored) {
            // Closing is best-effort and idempotent.
        }
    }

    private void process(String line) {
        NetworkMessage request;
        try {
            request = codec.decode(line);
        } catch (ProtocolException exception) {
            send(NetworkMessage.protocolErrorEvent(
                    exception.getErrorCode(), exception.getMessage()));
            return;
        }

        try {
            NetworkMessage response = router.route(this, request);
            send(response);
        } catch (RuntimeException exception) {
            if (request.getType() == MessageType.REQUEST) {
                send(NetworkMessage.errorResponse(
                        request,
                        ProtocolErrorCode.INTERNAL_ERROR,
                        "The server could not process the request."
                ));
            } else {
                send(NetworkMessage.protocolErrorEvent(
                        ProtocolErrorCode.INTERNAL_ERROR,
                        "The server could not process the message."
                ));
            }
        }
    }
}
