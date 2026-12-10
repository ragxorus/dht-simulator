package dht.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Paramètres d'une simulation, tels que lus dans le fichier YAML (voir {@link ConfigLoader}). */
public final class SimulationConfig {

    public enum Topology { CHORD, KADEMLIA }

    public enum EventType {
        JOIN,       // un nœud rejoint le réseau
        LEAVE,      // un nœud part proprement (transfère ses données)
        CRASH,      // un nœud disparaît brutalement
        PUT,        // stockage d'une clé
        GET,        // lecture d'une clé
        STABILIZE   // tour de maintenance de tous les nœuds
    }

    /**
     * Un événement planifié. {@code time} est relatif à la fin de la phase d'amorçage.
     * {@code node} : cible (JOIN/LEAVE/CRASH) ou émetteur (PUT/GET) ; null = choix aléatoire.
     */
    public record EventSpec(int time, EventType type, Integer node, String key, String value) {}

    // ---- section simulation
    public long seed = 42L;
    public int ringBits = 6;
    public Topology topology = Topology.CHORD;
    public int initialNodes = 8;
    /** -1 = taille de l'anneau. */
    public int maxNodes = -1;
    public List<Integer> nodeIds = new ArrayList<>();
    public int leafSetSize = 2;
    public int replicaSetSize = 1;
    /** Nombre max de liens longue distance : doigts (Chord) / buckets lointains (Kademlia). -1 = ring_bits. */
    public int longLinks = -1;
    /** 0 = pas de stabilisation périodique. */
    public int stabilizationPeriod = 0;

    // ---- section transport
    public int latency = 10;
    public double jitter = 0.2;
    public double lossRate = 0.0;

    // ---- section kademlia
    public int alpha = 2;
    /** -1 = replica_set_size. */
    public int bucketSize = -1;

    // ---- événements
    public List<EventSpec> events = new ArrayList<>();

    private static IllegalArgumentException bad(String msg) { return new IllegalArgumentException(msg); }

    /** Vérifie la cohérence des paramètres et résout les valeurs par défaut (-1). */
    public void validate() {
        if (ringBits < 1 || ringBits > 30) throw bad("simulation.ring_bits doit être entre 1 et 30");
        int ring = 1 << ringBits;

        if (maxNodes == -1) maxNodes = ring;
        if (maxNodes < 1 || maxNodes > ring)
            throw bad("simulation.max_nodes doit être entre 1 et " + ring + " (taille de l'anneau)");

        if (!nodeIds.isEmpty()) {
            if (nodeIds.size() != initialNodes)
                throw bad("simulation.node_ids contient " + nodeIds.size()
                        + " identifiants mais initial_nodes vaut " + initialNodes);
            Set<Integer> seen = new HashSet<>();
            for (int id : nodeIds) {
                if (id < 0 || id >= ring) throw bad("identifiant hors anneau [0," + (ring - 1) + "] : " + id);
                if (!seen.add(id)) throw bad("identifiant en double dans node_ids : " + id);
            }
        }
        if (initialNodes < 1 || initialNodes > maxNodes)
            throw bad("simulation.initial_nodes doit être entre 1 et max_nodes (" + maxNodes + ")");

        if (leafSetSize < 0) throw bad("simulation.leaf_set_size doit être >= 0");
        if (replicaSetSize < 1) throw bad("simulation.replica_set_size doit être >= 1");
        if (longLinks == -1) longLinks = ringBits;
        if (longLinks < 0) throw bad("simulation.long_links doit être >= 0");
        longLinks = Math.min(longLinks, ringBits);
        if (stabilizationPeriod < 0) throw bad("simulation.stabilization_period doit être >= 0");
        if (topology == Topology.CHORD && replicaSetSize - 1 > leafSetSize)
            throw bad("Chord : replica_set_size-1 (" + (replicaSetSize - 1) + ") ne peut pas dépasser leaf_set_size ("
                    + leafSetSize + "), car les copies sont placées sur les successeurs du leaf set");

        if (latency < 1) throw bad("transport.latency doit être >= 1");
        if (jitter < 0 || jitter > 1) throw bad("transport.jitter doit être entre 0 et 1");
        if (lossRate < 0 || lossRate > 1) throw bad("transport.loss_rate doit être entre 0 et 1");

        if (alpha < 1) throw bad("kademlia.alpha doit être >= 1");
        if (bucketSize == -1) bucketSize = replicaSetSize;
        if (bucketSize < 1) throw bad("kademlia.bucket_size doit être >= 1");

        int i = 0;
        for (EventSpec e : events) {
            String w = "events[" + i++ + "] (" + e.type() + ")";
            if (e.time() < 0) throw bad(w + " : time doit être >= 0");
            if (e.node() != null && (e.node() < 0 || e.node() >= ring)) throw bad(w + " : node hors anneau");
            if (e.type() == EventType.PUT && (e.key() == null || e.value() == null))
                throw bad(w + " : 'key' et 'value' sont obligatoires");
            if (e.type() == EventType.GET && e.key() == null) throw bad(w + " : 'key' est obligatoire");
        }
    }

    /** Identifiants des nœuds de départ : ceux de node_ids, sinon tirés au hasard (reproductible via seed). */
    public List<Integer> resolveInitialIds() {
        if (!nodeIds.isEmpty()) return new ArrayList<>(nodeIds);
        Random rnd = new Random(seed);
        Set<Integer> ids = new java.util.TreeSet<>();
        while (ids.size() < initialNodes) ids.add(rnd.nextInt(1 << ringBits));
        return new ArrayList<>(ids);
    }
}
