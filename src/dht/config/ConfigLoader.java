package dht.config;

import dht.config.SimulationConfig.EventSpec;
import dht.config.SimulationConfig.EventType;
import dht.config.SimulationConfig.Topology;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Lit un fichier YAML et produit une {@link SimulationConfig} validée. */
public final class ConfigLoader {
    private ConfigLoader() {}

    /** @throws IllegalArgumentException si le YAML est invalide ou incohérent */
    public static SimulationConfig load(Path path) throws IOException {
        Object root;
        try (Reader reader = Files.newBufferedReader(path)) {
            root = new Yaml().load(reader);
        } catch (RuntimeException e) {
            if (e instanceof IllegalArgumentException) throw e;
            throw new IllegalArgumentException("YAML illisible : " + e.getMessage());
        }
        return parse(root);
    }

    static SimulationConfig parse(Object rootObj) {
        Map<String, Object> root = asMap(rootObj, "document");
        check(root, Set.of("simulation", "transport", "kademlia", "events"), "document");
        SimulationConfig c = new SimulationConfig();

        Map<String, Object> sim = asMap(root.get("simulation"), "simulation");
        check(sim, Set.of("seed", "ring_bits", "topology", "initial_nodes", "max_nodes", "node_ids",
                "leaf_set_size", "replica_set_size", "long_links", "stabilization_period"), "simulation");
        c.seed = getLong(sim, "seed", c.seed, "simulation");
        c.ringBits = getInt(sim, "ring_bits", c.ringBits, "simulation");
        if (sim.get("topology") != null) c.topology = parseTopology(String.valueOf(sim.get("topology")));
        c.maxNodes = getInt(sim, "max_nodes", c.maxNodes, "simulation");
        c.leafSetSize = getInt(sim, "leaf_set_size", c.leafSetSize, "simulation");
        c.replicaSetSize = getInt(sim, "replica_set_size", c.replicaSetSize, "simulation");
        c.longLinks = getInt(sim, "long_links", c.longLinks, "simulation");
        c.stabilizationPeriod = getInt(sim, "stabilization_period", c.stabilizationPeriod, "simulation");
        Object ids = sim.get("node_ids");
        if (ids != null) {
            if (!(ids instanceof List<?> list)) throw new IllegalArgumentException("simulation.node_ids doit être une liste");
            for (Object o : list) {
                if (!(o instanceof Number n)) throw new IllegalArgumentException("simulation.node_ids : entier attendu, reçu " + o);
                c.nodeIds.add(n.intValue());
            }
        }
        c.initialNodes = getInt(sim, "initial_nodes", c.nodeIds.isEmpty() ? c.initialNodes : c.nodeIds.size(), "simulation");

        Map<String, Object> tr = asMap(root.get("transport"), "transport");
        check(tr, Set.of("latency", "jitter", "loss_rate"), "transport");
        c.latency = getInt(tr, "latency", c.latency, "transport");
        c.jitter = getDouble(tr, "jitter", c.jitter, "transport");
        c.lossRate = getDouble(tr, "loss_rate", c.lossRate, "transport");

        Map<String, Object> kad = asMap(root.get("kademlia"), "kademlia");
        check(kad, Set.of("alpha", "bucket_size"), "kademlia");
        c.alpha = getInt(kad, "alpha", c.alpha, "kademlia");
        c.bucketSize = getInt(kad, "bucket_size", c.bucketSize, "kademlia");

        parseEvents(root.get("events"), c);
        c.validate();
        return c;
    }

    private static void parseEvents(Object ev, SimulationConfig c) {
        if (ev == null) return;
        if (!(ev instanceof List<?> list)) throw new IllegalArgumentException("'events' doit être une liste");
        int i = 0;
        for (Object o : list) {
            String where = "events[" + i++ + "]";
            Map<String, Object> m = asMap(o, where);
            check(m, Set.of("time", "type", "node", "key", "value", "count", "interval"), where);
            if (!m.containsKey("type")) throw new IllegalArgumentException(where + " : 'type' manquant");
            EventType type = parseType(String.valueOf(m.get("type")), where);
            int time = getInt(m, "time", 0, where);
            Integer node = m.containsKey("node") ? Integer.valueOf(getInt(m, "node", 0, where)) : null;
            String key = m.containsKey("key") ? String.valueOf(m.get("key")) : null;
            String value = m.containsKey("value") ? String.valueOf(m.get("value")) : null;
            int count = getInt(m, "count", 1, where);
            int interval = getInt(m, "interval", 0, where);
            if (count < 1) throw new IllegalArgumentException(where + " : count doit être >= 1");
            if (count > 1 && (node != null || !(type == EventType.JOIN || type == EventType.LEAVE || type == EventType.CRASH)))
                throw new IllegalArgumentException(where + " : count > 1 n'est permis que pour join/leave/crash sans 'node'");
            for (int j = 0; j < count; j++) {
                c.events.add(new EventSpec(time + j * interval, type, node, key, value));
            }
        }
    }

    private static Topology parseTopology(String s) {
        return switch (s.trim().toLowerCase(Locale.ROOT)) {
            case "chord" -> Topology.CHORD;
            case "kademlia", "kad" -> Topology.KADEMLIA;
            default -> throw new IllegalArgumentException("simulation.topology inconnue : '" + s + "' (chord | kademlia)");
        };
    }

    private static EventType parseType(String s, String where) {
        return switch (s.trim().toLowerCase(Locale.ROOT)) {
            case "join", "add_node" -> EventType.JOIN;
            case "leave", "remove_node" -> EventType.LEAVE;
            case "crash", "fail" -> EventType.CRASH;
            case "put" -> EventType.PUT;
            case "get", "lookup" -> EventType.GET;
            case "stabilize" -> EventType.STABILIZE;
            default -> throw new IllegalArgumentException(where + " : type inconnu '" + s
                    + "' (join | leave | crash | put | get | stabilize)");
        };
    }

    // ---------------------------------------------------------------- utilitaires

    private static Map<String, Object> asMap(Object o, String where) {
        if (o == null) return Map.of();
        if (!(o instanceof Map<?, ?> m)) throw new IllegalArgumentException(where + " doit être un dictionnaire YAML");
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }

    /** Détecte les fautes de frappe dans les noms de clés. */
    private static void check(Map<String, Object> m, Set<String> allowed, String where) {
        for (String k : m.keySet()) {
            if (!allowed.contains(k))
                throw new IllegalArgumentException(where + " : clé inconnue '" + k + "' (autorisées : " + new java.util.TreeSet<>(allowed) + ")");
        }
    }

    private static int getInt(Map<String, Object> m, String key, int def, String where) {
        Object v = m.get(key);
        if (v == null) return def;
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) return n.intValue();
        throw new IllegalArgumentException(where + "." + key + " : entier attendu, reçu '" + v + "'");
    }

    private static long getLong(Map<String, Object> m, String key, long def, String where) {
        Object v = m.get(key);
        if (v == null) return def;
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) return n.longValue();
        throw new IllegalArgumentException(where + "." + key + " : entier attendu, reçu '" + v + "'");
    }

    private static double getDouble(Map<String, Object> m, String key, double def, String where) {
        Object v = m.get(key);
        if (v == null) return def;
        if (v instanceof Number n) return n.doubleValue();
        throw new IllegalArgumentException(where + "." + key + " : nombre attendu, reçu '" + v + "'");
    }
}
