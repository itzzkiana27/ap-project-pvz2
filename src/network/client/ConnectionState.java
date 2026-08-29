package network.client;

/** Observable lifecycle of the asynchronous multiplayer connection. */
public enum ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    CLOSED
}
