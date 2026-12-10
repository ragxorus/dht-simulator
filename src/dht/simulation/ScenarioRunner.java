package dht.simulation;

import dht.config.SimulationConfig;
import dht.config.SimulationConfig.EventSpec;
import dht.core.Hashing;
import dht.core.Node;
import dht.event.ActionEvent;
import dht.event.EventManager;
import dht.overlay.Chord;

import java.util.List;

/** Déroule un scénario décrit par une {@link SimulationConfig} : amorçage, événements, état final. */
public final class ScenarioRunner {
    private final SimulationConfig cfg;
    private final Simulator sim;
    private final EventManager em;

    public ScenarioRunner(SimulationConfig cfg) {
        this.cfg = cfg;
        this.sim = new Simulator(cfg);
        this.em = sim.getEventManager();
    }

    public Simulator getSimulator() { return sim; }

    public void run() {
        System.out.println("=== Configuration ===");
        System.out.println("  topologie=" + cfg.topology + " anneau=2^" + cfg.ringBits + "=" + Hashing.RING_SIZE
                + " départ=" + cfg.initialNodes + " max=" + cfg.maxNodes
                + " leaf_set=" + cfg.leafSetSize + " réplicas=" + cfg.replicaSetSize
                + " liens_longs=" + cfg.longLinks + " graine=" + cfg.seed);

        System.out.println();
        System.out.println("=== Amorçage : " + cfg.initialNodes + " nœuds ===");
        // un nœud à la fois : chaque adhésion se termine avant la suivante (anneau toujours cohérent)
        for (int id : cfg.resolveInitialIds()) {
            sim.joinNode(id);
            sim.run();
        }
        sim.stabilize();
        printState();

        System.out.println();
        System.out.println("=== Événements (" + cfg.events.size() + ") ===");
        int base = em.getCurrentTime();
        for (EventSpec spec : cfg.events) {
            em.schedule(new ActionEvent(base + spec.time(), spec.type().name(), () -> execute(spec)));
        }
        if (cfg.stabilizationPeriod > 0) scheduleStabilization(base + cfg.stabilizationPeriod);
        sim.run();

        System.out.println();
        System.out.println("=== État final (après stabilisation) ===");
        sim.stabilize();
        printState();
    }

    private void scheduleStabilization(int at) {
        em.schedule(new ActionEvent(at, "STABILIZE", () -> {
            System.out.println("[t=" + em.getCurrentTime() + "] stabilisation périodique");
            sim.stabilize();
            if (em.hasNext()) scheduleStabilization(em.getCurrentTime() + cfg.stabilizationPeriod);
        }));
    }

    private void execute(EventSpec spec) {
        String t = "[t=" + em.getCurrentTime() + "] ";
        switch (spec.type()) {
            case JOIN -> {
                Node n = spec.node() != null ? sim.joinNode(spec.node()) : sim.joinRandomNode();
                if (n != null) System.out.println(t + "JOIN nœud " + n.getId() + " (réseau : " + sim.getNetwork().size() + " nœuds)");
            }
            case LEAVE, CRASH -> {
                boolean graceful = spec.type() == SimulationConfig.EventType.LEAVE;
                Node target = spec.node() != null ? sim.getNetwork().getNode(spec.node()) : sim.randomAliveNode();
                if (target == null) { System.out.println(t + spec.type() + " ignoré : nœud introuvable"); return; }
                System.out.println(t + spec.type() + " nœud " + target.getId());
                sim.removeNode(target.getId(), graceful);
            }
            case PUT -> {
                Node from = pick(spec.node(), t, "PUT");
                if (from == null) return;
                System.out.println(t + "PUT " + spec.key() + " (hash=" + Hashing.hashKey(spec.key()) + ") depuis " + from.getId());
                from.getDht().put(spec.key(), spec.value());
            }
            case GET -> {
                Node from = pick(spec.node(), t, "GET");
                if (from == null) return;
                System.out.println(t + "GET " + spec.key() + " (hash=" + Hashing.hashKey(spec.key()) + ") depuis " + from.getId());
                from.getDht().lookup(from.getId(), spec.key());
            }
            case STABILIZE -> {
                System.out.println(t + "STABILIZE");
                sim.stabilize();
            }
        }
    }

    private Node pick(Integer id, String t, String what) {
        Node n = id != null ? sim.getNetwork().getNode(id) : sim.randomAliveNode();
        if (n == null) System.out.println(t + what + " ignoré : nœud émetteur introuvable");
        return n;
    }

    private void printState() {
        List<Node> nodes = sim.getAllNodes();
        System.out.println("  " + nodes.size() + " nœuds");
        for (Node n : nodes) {
            if (n.getDht() instanceof Chord c) {
                StringBuilder fingers = new StringBuilder();
                for (Node f : c.getFingerTable()) fingers.append(f == null ? "-" : f.getId()).append(' ');
                StringBuilder leaf = new StringBuilder();
                for (Node l : c.getLeafSet()) leaf.append(l.getId()).append(' ');
                System.out.println("  nœud " + n.getId()
                        + " | succ=" + (c.getSuccessor() == null ? "-" : c.getSuccessor().getId())
                        + " pred=" + (c.getPredecessor() == null ? "-" : c.getPredecessor().getId())
                        + " | leaf: " + leaf + "| doigts: " + fingers
                        + "| clés=" + new java.util.TreeSet<>(c.getStore().keySet()));
            } else {
                System.out.println("  " + n.getDht());
            }
        }
    }
}
