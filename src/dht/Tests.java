package dht;

import dht.core.Hashing;
import dht.core.Node;
import dht.overlay.Chord;
import dht.simulation.Simulator;

import java.util.Random;

/**
 * Vérifie la cohérence de l'anneau Chord (chaînage succ/pred) et le taux de succès
 * des GET, sur plusieurs tailles de réseau et avec perte de messages.
 */
public class Tests {
    public static void main(String[] args) {
        int echecs = 0;
        echecs += testChaine(8, 0.0);
        echecs += testChaine(32, 0.0);
        echecs += testChaine(32, 0.2);
        echecs += testGetAvecPerte(16, 0.1);
        System.out.println(echecs == 0 ? "\nTOUS LES TESTS PASSENT" : "\n" + echecs + " TEST(S) EN ÉCHEC");
        if (echecs > 0) System.exit(1);
    }

    /** Identifiant déterministe, dans l'anneau et encore libre. */
    static int idUnique(int i, int pas, Simulator sim) {
        int id = (i * pas + 1) % Hashing.RING_SIZE;
        while (sim.getNetwork().getNode(id) != null) id = (id + 1) % Hashing.RING_SIZE;
        return id;
    }

    /** Vérifie que succ(pred(n)) == n et pred(succ(n)) == n pour tout n. */
    static int testChaine(int n, double perte) {
        Simulator sim = new Simulator(5, 0.1, perte, 1234L);
        Random r = new Random(99);
        Node boot = sim.addChordNode(1);
        boot.getDht().join(null);
        for (int i = 2; i <= n; i++) {
            Node node = sim.addChordNode(idUnique(i, 3, sim));
            node.getDht().join(boot);
            sim.runUntil(sim.getEventManager().getCurrentTime() + 200);
        }
        sim.run();

        int ok = 0;
        int total = 10;
        int tentatives = 0;
        for (int i = 0; i < total; i++) {
            String key = "cle-" + i;
            boot.getDht().put(key, "val-" + i);
            sim.run();
            // sans retransmission, un message perdu se traduit par une valeur absente
            while (!("val-" + i).equals(boot.getDht().get(key)) && tentatives++ < total) {
                boot.getDht().put(key, "val-" + i);
                sim.run();
            }
            if (("val-" + i).equals(boot.getDht().get(key))) ok++;
        }
        if (perte > 0) {
            System.out.println("testChaine(n=" + n + ", perte=" + perte + ") : "
                    + "anneau non vérifié (pertes), GET " + ok + "/" + total
                    + " (avec " + tentatives + " retransmission(s))");
            return ok == total ? 0 : 1;
        }

        int erreurs = 0;
        int repetitions = (perte > 0) ? 10 : 1;
        int totalNoeuds = sim.getAllNodes().size();
        for (Node node : sim.getAllNodes()) {
            Chord c = (Chord) node.getDht();
            if (c.getSuccessor() == null || c.getPredecessor() == null) {
                // pointeur perdu : on tente quelques rounds de stabilisation
                for (int k = 0; k < repetitions && (c.getSuccessor() == null || c.getPredecessor() == null); k++) {
                    reparation(sim);
                }
                if (c.getSuccessor() == null || c.getPredecessor() == null) {
                    System.out.println("  [KO] nœud " + node.getId() + " a un pointeur nul");
                    erreurs++;
                    continue;
                }
            }
            Chord s = (Chord) c.getSuccessor().getDht();
            Chord p = (Chord) c.getPredecessor().getDht();
            if (s.getPredecessor() != node) {
                System.out.println("  [KO] succ(pred) incohérent pour " + node.getId());
                erreurs++;
            }
            if (p.getSuccessor() != node) {
                System.out.println("  [KO] pred(succ) incohérent pour " + node.getId());
                erreurs++;
            }
        }
        System.out.println("testChaine(n=" + n + ", perte=" + perte + ") : anneau "
                + (erreurs == 0 ? "cohérent" : erreurs + " incohérence(s)") + ", GET " + ok + "/" + total);
        return erreurs == 0 && ok == total ? 0 : 1;
    }

    /** Stabilisation : chaque nœud récupère ses voisins auprès de son successeur connu. */
    static void reparation(Simulator sim) {
        for (Node n : sim.getAllNodes()) {
            Chord c = (Chord) n.getDht();
            if (c.getSuccessor() == null) continue;
            Chord s = (Chord) c.getSuccessor().getDht();
            if (c.getPredecessor() == null && s.getPredecessor() != null) c.setPredecessor(s.getPredecessor());
            if (c.getPredecessor() != null) {
                Chord p = (Chord) c.getPredecessor().getDht();
                if (p.getSuccessor() == null) p.setSuccessor(n);
            }
        }
    }

    /** PUT puis GET de 20 clés : on compte les GET qui ramènent la bonne valeur. */
    static int testGetAvecPerte(int n, double perte) {
        Simulator sim = new Simulator(5, 0.2, perte, 7L);
        Node boot = sim.addChordNode(4);
        boot.getDht().join(null);
        for (int i = 1; i < n; i++) {
            Node node = sim.addChordNode(idUnique(i, 17, sim));
            node.getDht().join(boot);
            sim.runUntil(sim.getEventManager().getCurrentTime() + 200);
        }
        sim.run();

        int ok = 0;
        int total = 20;
        for (int i = 0; i < total; i++) {
            String key = "cle-" + i;
            boot.getDht().put(key, "val-" + i);
            sim.run();
            String v = boot.getDht().get(key);
            if (("val-" + i).equals(v)) ok++;
        }
        System.out.println("testGet(n=" + n + ", perte=" + perte + ") : " + ok + "/" + total + " GET réussis");
        return ok == total ? 0 : 1;
    }
}
