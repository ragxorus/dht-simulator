package dht.simulation;

import dht.config.SimulationConfig;
import dht.core.Hashing;
import dht.core.Network;
import dht.core.Node;
import dht.event.Event;
import dht.event.EventManager;
import dht.overlay.Chord;
import dht.overlay.Kademlia;
import dht.transport.TransportLayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Orchestre la simulation : réseau, transport, horloge et boucle d'événements. */
public class Simulator {
    private final EventManager eventManager = new EventManager();
    private final Network network = new Network();
    private final TransportLayer transportLayer;
    private final List<Node> allNodes = new ArrayList<>();
    private final Random rng;

    // paramètres appliqués aux nœuds créés (valeurs par défaut = ancien comportement)
    private SimulationConfig.Topology topology = SimulationConfig.Topology.CHORD;
    private int leafSetSize = 2;
    private int replicaSetSize = 1;
    private int longLinks = Integer.MAX_VALUE;
    private int maxNodes = Integer.MAX_VALUE;
    private int alpha = 2;
    private int bucketSize = 2;

    public Simulator(int latency, double jitter, double lossRate, long seed) {
        this.transportLayer = new TransportLayer(latency, jitter, lossRate, seed, eventManager, network);
        this.rng = new Random(seed * 31 + 17);
    }

    /** Construit le simulateur depuis une configuration validée. */
    public Simulator(SimulationConfig cfg) {
        this(cfg.latency, cfg.jitter, cfg.lossRate, cfg.seed);
        Hashing.configure(cfg.ringBits);
        this.topology = cfg.topology;
        this.leafSetSize = cfg.leafSetSize;
        this.replicaSetSize = cfg.replicaSetSize;
        this.longLinks = cfg.longLinks;
        this.maxNodes = cfg.maxNodes;
        this.alpha = cfg.alpha;
        this.bucketSize = cfg.bucketSize;
    }

    // ---------------------------------------------------------------- création de nœuds

    /** Crée un nœud Chord d'identifiant donné et l'ajoute au réseau (sans le faire rejoindre). */
    public Node addChordNode(int id) {
        Node n = new Node(id);
        n.attach(network, transportLayer, new Chord(n, leafSetSize, replicaSetSize, longLinks));
        network.addNode(n);
        allNodes.add(n);
        return n;
    }

    public Node addKademliaNode(int id, int alpha, int k) {
        Node n = new Node(id);
        n.attach(network, transportLayer, new Kademlia(n, alpha, k, k, longLinks));
        network.addNode(n);
        allNodes.add(n);
        return n;
    }

    /** Crée un nœud du type configuré (Chord ou Kademlia). */
    public Node addNode(int id) {
        if (topology == SimulationConfig.Topology.CHORD) return addChordNode(id);
        Node n = new Node(id);
        n.attach(network, transportLayer, new Kademlia(n, alpha, bucketSize, replicaSetSize, longLinks));
        network.addNode(n);
        allNodes.add(n);
        return n;
    }

    // ---------------------------------------------------------------- dynamique du réseau

    /** Ajoute un nœud et le fait rejoindre via le premier nœud vivant. Retourne null si refusé. */
    public Node joinNode(int id) {
        if (network.size() >= maxNodes) {
            System.out.println("  [sim] JOIN " + id + " refusé : max_nodes (" + maxNodes + ") atteint");
            return null;
        }
        if (id < 0 || id >= Hashing.RING_SIZE || network.getNode(id) != null) {
            System.out.println("  [sim] JOIN " + id + " refusé : identifiant invalide ou déjà utilisé");
            return null;
        }
        Node bootstrap = allNodes.isEmpty() ? null : allNodes.get(0);
        Node n = addNode(id);
        n.getDht().join(bootstrap);
        return n;
    }

    /** Comme {@link #joinNode(int)} avec un identifiant libre tiré au hasard. */
    public Node joinRandomNode() {
        if (network.size() >= Hashing.RING_SIZE) {
            System.out.println("  [sim] JOIN refusé : anneau plein");
            return null;
        }
        int id;
        do { id = rng.nextInt(Hashing.RING_SIZE); } while (network.getNode(id) != null);
        return joinNode(id);
    }

    /**
     * Retire un nœud. {@code graceful} = départ propre (il passe ses données avant de partir) ;
     * sinon panne brutale : seules les copies (replica_set_size) sauvent les clés.
     */
    public boolean removeNode(int id, boolean graceful) {
        Node n = network.getNode(id);
        if (n == null) {
            System.out.println("  [sim] nœud " + id + " absent, rien à retirer");
            return false;
        }
        if (graceful) n.getDht().onLeaving();
        network.removeNode(id);
        allNodes.remove(n);
        for (Node other : new ArrayList<>(allNodes)) other.getDht().onPeerRemoved(n);
        return true;
    }

    /** Fait tourner la maintenance de tous les nœuds (3 tours : le temps de converger). */
    public void stabilize() {
        for (int round = 0; round < 3; round++) {
            for (Node n : new ArrayList<>(allNodes)) n.getDht().stabilize();
        }
    }

    public Node randomAliveNode() {
        return allNodes.isEmpty() ? null : allNodes.get(rng.nextInt(allNodes.size()));
    }

    // ---------------------------------------------------------------- boucle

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
        new ArrayList<>(network.getNodes()).forEach(n -> network.removeNode(n.getId()));
        allNodes.clear();
    }

    public EventManager getEventManager() { return eventManager; }
    public Network getNetwork() { return network; }
    public TransportLayer getTransportLayer() { return transportLayer; }
    public List<Node> getAllNodes() { return allNodes; }
}
