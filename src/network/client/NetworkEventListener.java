package network.client;

import network.protocol.NetworkMessage;

/** Receives unsolicited server events on the network reader thread. */
@FunctionalInterface
public interface NetworkEventListener {
    void onEvent(NetworkMessage event);
}
