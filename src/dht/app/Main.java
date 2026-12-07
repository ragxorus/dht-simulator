package dht.app;

import dht.overlay.Chord;
import dht.core.Hashing;
import dht.core.Node;
import dht.simulation.Simulator;

/**
 * Scénario de démonstration :
 * 1) 8 nœuds Chord rejoignent l'anneau un par un,
 * 2) on affiche l'anneau (successeurs / prédécesseurs),
 * 3) on stocke quelques clés et on les relit en suivant les sauts,
 * 4) idem avec Kademlia pour comparer le nombre de sauts.
 */
public class Main {
    public static void main(String[] args) {
        int[] ids = {3, 14, 22, 35, 40, 51, 58, 62};

        System.out.println("=== 1. Anneau Chord (m=" + Hashing.M + ", " + Hashing.RING_SIZE + " positions) ===");
        Simulator sim = new Simulator(10, 0.2, 0.0, 42L);
        Node bootstrap = sim.addChordNode(ids[0]);
        bootstrap.getDht().join(null);
        for (int i = 1; i < ids.length; i++) {
            Node n = sim.addChordNode(ids[i]);
            n.getDht().join(bootstrap);
        }
        sim.run();
        printRing(sim);

        System.out.println();
        System.out.println("=== 2. PUT / GET (clés hachées sur l'anneau) ===");
        String[] keys = {"photo.jpg", "rapport.pdf", "musique.mp3", "notes.txt", "facture.pdf"};
        Node anyNode = sim.getNetwork().getNode(ids[0]);
        for (String key : keys) {
            anyNode.getDht().put(key, "valeur-de-" + key);
            System.out.println("  PUT " + key + " (hash=" + Hashing.hashKey(key) + ")");
        }
        sim.run();

        for (String key : keys) {
            System.out.println("  -> GET " + key + " (hash=" + Hashing.hashKey(key) + ")");
            anyNode.getDht().lookup(anyNode.getId(), key);
            sim.run();
        }

        System.out.println();
        System.out.println("=== 3. État des magasins locaux (Chord) ===");
        for (Node n : sim.getAllNodes()) System.out.println("  " + n.getDht());

        System.out.println();
        System.out.println("=== 4. Kademlia (alpha=2, k=2) sur les mêmes identifiants ===");
        Simulator kadSim = new Simulator(10, 0.2, 0.0, 7L);
        Node kb = kadSim.addKademliaNode(ids[0], 2, 2);
        kb.getDht().join(null);
        for (int i = 1; i < ids.length; i++) {
            Node n = kadSim.addKademliaNode(ids[i], 2, 2);
            n.getDht().join(kb);
        }
        kadSim.run();

        Node kn = kadSim.getNetwork().getNode(ids[0]);
        for (String key : keys) kn.getDht().put(key, "valeur-de-" + key);
        kadSim.run();
        for (String key : keys) {
            System.out.println("  -> GET " + key + " (hash=" + Hashing.hashKey(key) + ")");
            kn.getDht().lookup(kn.getId(), key);
            kadSim.run();
        }
        System.out.println();
        System.out.println("=== 5. État des magasins locaux (Kademlia) ===");
        for (Node n : kadSim.getAllNodes()) System.out.println("  " + n.getDht());
    }

    private static void printRing(Simulator sim) {
        for (Node n : sim.getAllNodes()) {
            Chord c = (Chord) n.getDht();
            StringBuilder fingers = new StringBuilder();
            for (Node f : c.getFingerTable()) {
                fingers.append(f == null ? "-" : f.getId()).append(' ');
            }
            System.out.println("  nœud " + n.getId()
                    + " | succ=" + (c.getSuccessor() == null ? "-" : c.getSuccessor().getId())
                    + " pred=" + (c.getPredecessor() == null ? "-" : c.getPredecessor().getId())
                    + " | doigts: " + fingers);
        }
    }
}
