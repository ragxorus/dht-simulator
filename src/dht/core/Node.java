package dht.core;

import dht.transport.TransportLayer;

import java.util.UUID;

/** Un nœud du réseau : identifiant, adresse, et son implémentation de DHT. */
public class Node {
    private final int id;
    private final UUID macAddress;
    private DHT dht;
    private Network network;
    private TransportLayer transportLayer;

    public Node(int id) {
        this.id = id;
        this.macAddress = UUID.randomUUID();
    }

    public void attach(Network network, TransportLayer transportLayer, DHT dht) {
        this.network = network;
        this.transportLayer = transportLayer;
        this.dht = dht;
    }

    /** Envoie un message à un autre nœud via la couche transport. */
    public void send(Message msg) {
        if (transportLayer == null) {
            throw new IllegalStateException("nœud " + id + " non attaché au réseau");
        }
        transportLayer.send(msg);
    }

    /** Point d'entrée des messages reçus : on délègue à l'overlay. */
    public void receive(Message msg) {
        dht.handle(msg);
    }

    public int getId() { return id; }
    public UUID getMacAddress() { return macAddress; }
    public DHT getDht() { return dht; }
    public Network getNetwork() { return network; }

    @Override
    public String toString() { return "Node(" + id + ")"; }
}
