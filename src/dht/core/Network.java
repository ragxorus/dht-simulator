package dht.core;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Ensemble des nœuds joignables, indexés par identifiant. */
public class Network {
    private final Map<Integer, Node> nodes = new LinkedHashMap<>();

    public Node getNode(int id) { return nodes.get(id); }

    public void addNode(Node node) {
        if (nodes.containsKey(node.getId())) {
            throw new IllegalArgumentException("identifiant déjà utilisé : " + node.getId());
        }
        nodes.put(node.getId(), node);
    }

    public void removeNode(int id) { nodes.remove(id); }

    public Collection<Node> getNodes() { return nodes.values(); }
    public int size() { return nodes.size(); }
}
