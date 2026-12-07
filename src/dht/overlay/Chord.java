package dht.overlay;

import dht.core.MessageType;
import dht.core.DHT;
import dht.core.Hashing;
import dht.core.Message;
import dht.core.Node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Anneau Chord : successeur / prédécesseur / table de doigts,
 * routage itératif par messages, PUT/GET stockés sur le successeur de la clé.
 *
 * Toutes les structures (successeur, prédécesseur, doigts, magasin) vivent ici,
 * sur le nœud porteur de cette instance de Chord.
 */
public class Chord implements DHT {
    private final Node self;
    private Node successor;
    private Node predecessor;
    private final List<Node> fingerTable = new ArrayList<>();
    private final Map<Integer, String> store = new HashMap<>();

    private final AtomicInteger messageCounter = new AtomicInteger();
    private int lastLookupHops = -1;

    /** Réponses en attente pour la recherche itérative du successeur. */
    private final Map<Integer, LookupState> pendingLookups = new HashMap<>();
    /** PUT dont on attend les acquittements, par corrélation. */
    private final Map<Integer, Integer> pendingPuts = new HashMap<>();

    private static class LookupState {
        int keyId;
        int hops;
        Node current;
    }

    public Chord(Node self) {
        this.self = self;
    }

    private Chord chordOf(Node n) { return (Chord) n.getDht(); }

    // ---------------------------------------------------------------- adhésion

    @Override
    public void join(Node bootstrap) {
        if (bootstrap == null || bootstrap == self) {
            successor = self;
            predecessor = self;
            rebuildFingers();
            return;
        }
        Message m = new Message(nextId(), self.getId(), bootstrap.getId(),
                MessageType.JOIN, String.valueOf(self.getId()));
        self.send(m);
    }

    /** Sur le nœud d'accueil : on renvoie le successeur du nouvel identifiant. */
    private void handleJoin(Message msg) {
        int newId = Integer.parseInt(msg.getContent());
        int keyId = newId; // on cherche le successeur du nouvel identifiant
        Message reply = new Message(nextId(), self.getId(), msg.getOrigin(),
                MessageType.JOIN_REPLY, String.valueOf(successorFor(keyId).getId()));
        reply.setCorrelationId(msg.getId());
        self.send(reply);
    }

    private void handleJoinReply(Message msg) {
        Node accueil = self.getNetwork().getNode(msg.getOrigin());
        Node succ = self.getNetwork().getNode(Integer.parseInt(msg.getContent()));
        if (succ == null) succ = self;

        // on s'insère entre l'ancien prédécesseur de succ et succ
        successor = succ;
        Node ancienPred = chordOf(succ).predecessor;
        if (ancienPred == null || ancienPred == succ) ancienPred = accueil;
        predecessor = ancienPred;
        chordOf(succ).predecessor = self;
        if (predecessor != null && predecessor != succ) {
            chordOf(predecessor).successor = self;
        }
        // si l'accueil était seul (succ == accueil), il doit nous pointer comme prédécesseur
        if (accueil != null && accueil != self && chordOf(accueil).successor == accueil) {
            chordOf(accueil).successor = self;
            chordOf(accueil).predecessor = self;
            chordOf(accueil).rebuildFingers();
        }
        rebuildFingers();
        System.out.println("  [chord] nœud " + self.getId() + " a rejoint : pred="
                + (predecessor == null ? "-" : predecessor.getId())
                + " succ=" + (successor == null ? "-" : successor.getId()));
    }

    // ---------------------------------------------------------------- outillage anneau

    /** Vrai si x appartient à l'intervalle ouvert (a, b) sur l'anneau. */
    private static boolean between(int x, int a, int b) {
        if (a < b) return x > a && x < b;
        if (a > b) return x > a || x < b;
        return x != a;
    }

    /** Vrai si {@code self} est responsable de l'identifiant {@code id}. */
    private boolean isResponsible(int id) {
        if (successor == null || successor == self) return true; // seul sur l'anneau
        int predId = predecessorId();
        if (predId == self.getId()) return false; // anneau pas encore complet vu d'ici
        return between(id, predId, self.getId());
    }

    /** Le nœud de la table de doigts le plus proche de {@code id} sans le dépasser. */
    private Node closestPrecedingNode(int id) {
        for (int i = fingerTable.size() - 1; i >= 0; i--) {
            Node f = fingerTable.get(i);
            if (f != null && f != self && between(f.getId(), self.getId(), id)) {
                return f;
            }
        }
        return successor == null ? self : successor;
    }

    private void rebuildFingers() {
        fingerTable.clear();
        for (int i = 0; i < Hashing.M; i++) {
            int start = (self.getId() + (1 << i)) % Hashing.RING_SIZE;
            fingerTable.add(successorFor(start));
        }
    }

    /** Successeur d'un identifiant, calculé localement à partir de l'anneau connu. */
    private Node successorFor(int id) {
        if (successor == null) return self;
        if (isResponsible(id)) return self;
        Node cur = self;
        for (int guard = 0; guard < 2 * Hashing.RING_SIZE; guard++) {
            Chord c = chordOf(cur);
            if (cur == c.successor) return cur;
            if (between(id, c.predecessorId(), cur.getId())) return cur;
            Node next = c.closestPrecedingNode(id);
            if (next == cur) return c.successor == null ? cur : c.successor;
            cur = next;
        }
        return cur;
    }

    private int predecessorId() {
        return predecessor == null ? self.getId() : predecessor.getId();
    }

    // ---------------------------------------------------------------- lookup

    @Override
    public void lookup(int requesterId, String key) {
        int keyId = Hashing.hashKey(key);
        Node start = self.getNetwork().getNode(requesterId);
        if (start == null) start = self;
        Message m = new Message(nextId(), self.getId(), start.getId(),
                MessageType.FIND_SUCCESSOR, String.valueOf(keyId));
        m.getHops().add(start.getId());
        if (start != self) {
            self.send(m);
            return;
        }
        startLookup(m);
    }

    /** Le requérant envoie sa requête à son nœud le plus proche de la cible. */
    private void startLookup(Message m) {
        int keyId = Integer.parseInt(m.getContent());
        LookupState st = new LookupState();
        st.keyId = keyId;
        pendingLookups.put(m.getCorrelationId(), st);
        Node next = self;
        Message q = new Message(nextId(), self.getId(), next.getId(),
                MessageType.FIND_SUCCESSOR, String.valueOf(keyId));
        q.setCorrelationId(m.getCorrelationId());
        q.getHops().addAll(m.getHops());
        self.send(q);
    }

    private void handleFindSuccessor(Message msg) {
        int keyId = Integer.parseInt(msg.getContent());
        if (isResponsible(keyId)) {
            Message reply = new Message(nextId(), self.getId(), msg.getOrigin(),
                    MessageType.SUCCESSOR_FOUND, String.valueOf(self.getId()));
            reply.setCorrelationId(msg.getCorrelationId());
            reply.getHops().addAll(msg.getHops());
            self.send(reply);
        } else {
            Node next = closestPrecedingNode(keyId);
            if (next == self || next == null) {
                // pas de progrès possible : on s'arrête sur soi-même plutôt que de boucler
                Message reply = new Message(nextId(), self.getId(), msg.getOrigin(),
                        MessageType.SUCCESSOR_FOUND, String.valueOf(self.getId()));
                reply.setCorrelationId(msg.getCorrelationId());
                reply.getHops().addAll(msg.getHops());
                self.send(reply);
                return;
            }
            Message fwd = new Message(nextId(), self.getId(), next.getId(),
                    MessageType.FIND_SUCCESSOR, msg.getContent());
            fwd.setCorrelationId(msg.getCorrelationId());
            fwd.getHops().addAll(msg.getHops());
            fwd.getHops().add(self.getId());
            self.send(fwd);
        }
    }

    /** Sur le requérant : la réponse donne le nœud responsable de la clé. */
    private void handleSuccessorFound(Message msg) {
        LookupState st = pendingLookups.get(msg.getCorrelationId());
        if (st == null) return;

        int ownerId = Integer.parseInt(msg.getContent());
        Node owner = self.getNetwork().getNode(ownerId);
        lastLookupHops = msg.getHops().size();
        String value = owner == null ? null : chordOf(owner).store.get(st.keyId);
        pendingLookups.remove(msg.getCorrelationId());
        System.out.println("  [chord] GET clé=" + st.keyId + " servie par nœud " + ownerId
                + " valeur=" + (value == null ? "<absente>" : value)
                + " en " + lastLookupHops + " sauts (chemin " + msg.getHops() + ")");
    }

    // ---------------------------------------------------------------- PUT / GET

    @Override
    public void put(String key, String value) {
        int keyId = Hashing.hashKey(key);
        Node owner = successorFor(keyId);
        Message m = new Message(nextId(), self.getId(), owner.getId(),
                MessageType.PUT, key + "|" + value + "|" + keyId);
        pendingPuts.put(m.getId(), keyId);
        if (owner == self) {
            self.receive(m);
        } else {
            self.send(m);
        }
    }

    @Override
    public String get(String key) {
        int keyId = Hashing.hashKey(key);
        Node owner = successorFor(keyId);
        return chordOf(owner).store.get(keyId);
    }

    // ---------------------------------------------------------------- réception

    @Override
    public void handle(Message msg) {
        switch (msg.getType()) {
            case JOIN -> handleJoin(msg);
            case JOIN_REPLY -> handleJoinReply(msg);
            case FIND_SUCCESSOR -> handleFindSuccessor(msg);
            case SUCCESSOR_FOUND -> {
                if (pendingLookups.containsKey(msg.getCorrelationId())) {
                    handleSuccessorFound(msg);
                }
            }
            case PUT -> {
                String[] p = msg.getContent().split("\\|", 3);
                int keyId = Integer.parseInt(p[2]);
                store.put(keyId, p[1]);
                Message ack = new Message(nextId(), self.getId(), msg.getOrigin(),
                        MessageType.PUT_REPLY, String.valueOf(keyId));
                ack.setCorrelationId(msg.getCorrelationId());
                self.send(ack);
            }
            case PUT_REPLY -> pendingPuts.remove(msg.getCorrelationId());
            case GET -> startLookup(msg);
            case GET_REPLY -> { /* non utilisé en Chord */ }
        }
    }

    @Override
    public int lastLookupHops() { return lastLookupHops; }

    private int nextId() { return messageCounter.incrementAndGet(); }

    public Node getSelf() { return self; }
    public Node getSuccessor() { return successor; }
    public Node getPredecessor() { return predecessor; }
    public List<Node> getFingerTable() { return fingerTable; }
    public Map<Integer, String> getStore() { return store; }
    /** Accesseur de secours (tests) : force le prédécesseur. */
    public void setPredecessor(Node p) { this.predecessor = p; }
    /** Accesseur de secours (tests) : force le successeur. */
    public void setSuccessor(Node s) { this.successor = s; }

    @Override
    public String toString() {
        return "Chord(id=" + self.getId() + ", succ=" + (successor == null ? "-" : successor.getId())
                + ", pred=" + (predecessor == null ? "-" : predecessor.getId())
                + ", clés=" + new java.util.TreeSet<>(store.keySet()) + ")";
    }
}
