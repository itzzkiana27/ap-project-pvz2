package server;

import network.protocol.NetworkMessage;

/** Handles one validated request action on a client worker thread. */
@FunctionalInterface
public interface ServerRequestHandler {
    NetworkMessage handle(ClientSession client, NetworkMessage request);
}
