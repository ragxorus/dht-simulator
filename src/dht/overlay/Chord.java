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
    /** Les {@code leafSetSize} successeurs les plus proches : sert à la réplication et à la réparation. */
    private final List<Node> leafSet = new ArrayList<>();
    private final int leafSetSize;
    private final int replicaSetSize;
    private final int longLinks;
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
        this(self, 2, 1, Integer.MAX_VALUE);
    }

    /**
     * @param leafSetSize    taille du leaf set (successeurs proches mémorisés)
     * @param replicaSetSize nombre total de copies d'une clé (propriétaire inclus)
     * @param longLinks      nombre max de doigts (liens longue distance) dans la table
     */
    public Chord(Node self, int leafSetSize, int replicaSetSize, int longLinks) {
        this.self = self;
        this.leafSetSize = Math.max(0, leafSetSize);
        this.replicaSetSize = Math.max(1, replicaSetSize);
        this.longLinks = Math.max(0, longLinks);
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

        // la réponse peut venir d'un anneau périmé (joins simultanés) : on avance jusqu'au vrai successeur
        for (int g = 0; g < Hashing.RING_SIZE && succ != self; g++) {
            Chord cs = chordOf(succ);
            Node p = cs.predecessor;
            if (p == null || p == succ || between(self.getId(), p.getId(), succ.getId())) break;
            if (cs.successor == null || cs.successor == succ) break;
            succ = cs.successor;
        }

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
        // on récupère auprès du successeur les clés dont on devient responsable
        if (succ != self && predecessor != null) {
            for (Map.Entry<Integer, String> e : chordOf(succ).store.entrySet()) {
                int k = e.getKey();
                if (k == self.getId() || between(k, predecessor.getId(), self.getId())) store.put(k, e.getValue());
            }
        }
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
            if (f != null && f != self && alive(f) && between(f.getId(), self.getId(), id)) {
                return f;
            }
        }
        return successor == null ? self : successor;
    }

    /** Vrai si le nœud est toujours membre du réseau (détection de panne simplifiée). */
    private boolean alive(Node n) {
        return n != null && self.getNetwork().getNode(n.getId()) == n;
    }

    /**
     * Reconstruit la table de doigts avec au plus {@code longLinks} entrées. Quand il y en a moins que
     * m, on garde les plus lointaines (2^(m-1), 2^(m-2)...) : les voisins proches sont déjà couverts
     * par le successeur et le leaf set.
     */
    private void rebuildFingers() {
        fingerTable.clear();
        int count = Math.min(longLinks, Hashing.M);
        for (int j = 0; j < count; j++) {
            int i = Hashing.M - count + j;
            int start = (self.getId() + (1 << i)) % Hashing.RING_SIZE;
            fingerTable.add(successorFor(start));
        }
        refreshLeafSet();
    }

    private void refreshLeafSet() {
        leafSet.clear();
        Node cur = successor;
        while (cur != null && cur != self && leafSet.size() < leafSetSize) {
            leafSet.add(cur);
            Node next = chordOf(cur).successor;
            if (next == null || leafSet.contains(next)) break;
            cur = next;
        }
    }

    /** Parmi leaf set et doigts encore vivants, le plus proche de nous dans le sens horaire. */
    private Node nearestAliveSuccessor() {
        List<Node> candidates = new ArrayList<>(leafSet);
        candidates.addAll(fingerTable);
        Node best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Node c : candidates) {
            if (c == null || c == self || !alive(c)) continue;
            int d = Math.floorMod(c.getId() - self.getId(), Hashing.RING_SIZE);
            if (d < bestDist) { bestDist = d; best = c; }
        }
        return best == null ? self : best;
    }

    // ---------------------------------------------------------------- départs, pannes, maintenance

    @Override
    public void onLeaving() {
        if (successor == null || successor == self) return;
        chordOf(successor).store.putAll(store);               // on passe nos données
        if (predecessor != null && predecessor != self) chordOf(predecessor).successor = successor;
        if (predecessor != null) chordOf(successor).predecessor = predecessor;
    }

    @Override
    public void onPeerRemoved(Node gone) {
        leafSet.remove(gone);
        if (predecessor == gone) predecessor = null;           // sera retrouvé par stabilize()
        if (successor == gone) successor = nearestAliveSuccessor();
    }

    /** Un tour de stabilisation à la Chord, puis rafraîchissement des doigts et du leaf set. */
    @Override
    public void stabilize() {
        if (successor == null) return;                         // adhésion pas terminée
        if (!alive(successor)) successor = nearestAliveSuccessor();
        if (predecessor != null && !alive(predecessor)) predecessor = null;
        if (successor == self) {
            if (predecessor == null) predecessor = self;
        } else {
            Chord cs = chordOf(successor);
            Node x = cs.predecessor;
            if (x != null && x != self && alive(x) && between(x.getId(), self.getId(), successor.getId())) {
                successor = x;
                cs = chordOf(x);
            }
            Node p = cs.predecessor;
            if (p == null || !alive(p) || between(self.getId(), p.getId(), successor.getId())) {
                cs.predecessor = self;                         // notify
            }
        }
        rebuildFingers();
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

    /** La réponse repart directement vers le demandeur initial (premier nœud de hops), pas vers le dernier relais. */
    private void handleFindSuccessor(Message msg) {
        int keyId = Integer.parseInt(msg.getContent());
        if (isResponsible(keyId)) {
            Message reply = new Message(nextId(), self.getId(), msg.getHops().get(0),
                    MessageType.SUCCESSOR_FOUND, String.valueOf(self.getId()));
            reply.setCorrelationId(msg.getCorrelationId());
            reply.getHops().addAll(msg.getHops());
            self.send(reply);
        } else {
            Node next = closestPrecedingNode(keyId);
            if (next == self || next == null) {
                // pas de progrès possible : on s'arrête sur soi-même plutôt que de boucler
                Message reply = new Message(nextId(), self.getId(), msg.getHops().get(0),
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
                String[] p = msg.getContent().split("\\|", 4);
                int keyId = Integer.parseInt(p[2]);
                store.put(keyId, p[1]);
                if (p.length == 3) { // copie primaire : on réplique sur les successeurs du leaf set
                    int copies = Math.min(replicaSetSize - 1, leafSet.size());
                    for (int i = 0; i < copies; i++) {
                        Node r = leafSet.get(i);
                        self.send(new Message(nextId(), self.getId(), r.getId(), MessageType.PUT,
                                p[0] + "|" + p[1] + "|" + keyId + "|R"));
                    }
                    Message ack = new Message(nextId(), self.getId(), msg.getOrigin(),
                            MessageType.PUT_REPLY, String.valueOf(keyId));
                    ack.setCorrelationId(msg.getCorrelationId());
                    self.send(ack);
                }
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
    public List<Node> getLeafSet() { return leafSet; }
    public int getReplicaSetSize() { return replicaSetSize; }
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
