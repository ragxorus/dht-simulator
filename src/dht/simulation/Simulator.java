package dht.simulation;

import dht.transport.TransportLayer;
import dht.core.Network;
import dht.core.Node;
import dht.event.Event;
import dht.event.EventManager;
import dht.overlay.Chord;
import dht.overlay.Kademlia;

import java.util.ArrayList;
import java.util.List;

/** Orchestre la simulation : réseau, transport, horloge et boucle d'événements. */
public class Simulator {
    private final EventManager eventManager = new EventManager();
    private final Network network = new Network();
    private final TransportLayer transportLayer;
    private final List<Node> allNodes = new ArrayList<>();

    public Simulator(int latency, double jitter, double lossRate, long seed) {
        this.transportLayer = new TransportLayer(latency, jitter, lossRate, seed, eventManager, network);
    }

    /** Crée un nœud Chord d'identifiant donné et l'ajoute au réseau. */
    public Node addChordNode(int id) {
        Node n = new Node(id);
        Chord chord = new Chord(n);
        n.attach(network, transportLayer, chord);
        network.addNode(n);
        allNodes.add(n);
        return n;
    }

    public Node addKademliaNode(int id, int alpha, int k) {
        Node n = new Node(id);
        Kademlia kad = new Kademlia(n, alpha, k);
        n.attach(network, transportLayer, kad);
        network.addNode(n);
        allNodes.add(n);
        return n;
    }

    public void run() {
        while (eventManager.hasNext()) {
            Event e = eventManager.next();
            e.trigger();
        }
    }

    /** Avance l'horloge jusqu'à {@code time} en traitant les événements. */
    public void runUntil(int time) {
        while (eventManager.hasNext() && eventManager.getCurrentTime() <= time) {
            eventManager.next().trigger();
        }
        eventManager.setCurrentTime(Math.max(eventManager.getCurrentTime(), time));
    }

    public void reset() {
        while (eventManager.hasNext()) eventManager.next();
        network.getNodes().forEach(n -> network.removeNode(n.getId()));
        allNodes.clear();
    }

    public EventManager getEventManager() { return eventManager; }
    public Network getNetwork() { return network; }
    public TransportLayer getTransportLayer() { return transportLayer; }
    public List<Node> getAllNodes() { return allNodes; }
}
