package server;

import network.protocol.NetworkMessage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Thread-safe ownership of all currently connected client sessions. */
public final class ConnectionRegistry {
    private final ConcurrentMap<String, ClientSession> clients =
            new ConcurrentHashMap<>();
    private final int maxClients;
    private final CopyOnWriteArrayList<Consumer<ClientSession>> disconnectListeners =
            new CopyOnWriteArrayList<>();

    public ConnectionRegistry(int maxClients) {
        if (maxClients < 1) {
            throw new IllegalArgumentException("maxClients must be positive.");
        }
        this.maxClients = maxClients;
    }

    public boolean register(ClientSession client) {
        if (client == null || clients.size() >= maxClients) {
            return false;
        }
        return clients.putIfAbsent(client.getConnectionId(), client) == null;
    }

    public void remove(ClientSession client) {
        if (client != null) {
            boolean removed = clients.remove(client.getConnectionId(), client);
            if (removed) {
                for (Consumer<ClientSession> listener : disconnectListeners) {
                    listener.accept(client);
                }
            }
        }
    }

    public void addDisconnectListener(Consumer<ClientSession> listener) {
        if (listener != null) {
            disconnectListeners.add(listener);
        }
    }

    public boolean isOnline(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        for (ClientSession client : clients.values()) {
            if (username.equals(client.getAuthenticatedUsername())) {
                return true;
            }
        }
        return false;
    }

    public boolean sendToUser(String username, NetworkMessage event) {
        boolean delivered = false;
        for (ClientSession client : snapshot()) {
            if (username != null && username.equals(client.getAuthenticatedUsername())) {
                delivered |= client.send(event);
            }
        }
        return delivered;
    }

    public int size() {
        return clients.size();
    }

    public Collection<ClientSession> snapshot() {
        return new ArrayList<>(clients.values());
    }

    public void broadcast(NetworkMessage event) {
        for (ClientSession client : snapshot()) {
            client.send(event);
        }
    }

    public void closeAll() {
        for (ClientSession client : snapshot()) {
            client.close();
        }
        clients.clear();
    }
}
