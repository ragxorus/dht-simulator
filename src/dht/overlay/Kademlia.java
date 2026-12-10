package dht.overlay;

import dht.core.MessageType;
import dht.core.DHT;
import dht.core.Hashing;
import dht.core.Message;
import dht.core.Node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Kademlia simplifié : buckets de k contacts, XOR, alpha recherches parallèles,
 * k replicas par clé.
 */
public class Kademlia implements DHT {
    private final Node self;
    private final List<List<Node>> buckets = new ArrayList<>();
    private final int alpha;
    private final int k;
    /** Nombre de copies d'une clé. */
    private final int replicas;
    /** Nombre max de buckets (distances) suivis : les {@code longLinks} plus lointains. */
    private final int longLinks;
    private final Map<Integer, String> store = new HashMap<>();
    private final AtomicInteger messageCounter = new AtomicInteger();
    /** Recherches en cours vues du requérant : corrélation -> état. */
    private final Map<Integer, LookupState> pendingLookups = new HashMap<>();

    private static class LookupState {
        int keyId;
        int hops;
        Set<Integer> asked = new LinkedHashSet<>();
        String best = null;
        int bestNode = -1;
        int outstanding = 0;
    }
    private int lastLookupHops = -1;

    public Kademlia(Node self, int alpha, int k) {
        this(self, alpha, k, k, Integer.MAX_VALUE);
    }

    /**
     * @param k         taille d'un bucket
     * @param replicas  nombre de copies d'une clé
     * @param longLinks nombre max de buckets conservés (0 = index du plus lointain)
     */
    public Kademlia(Node self, int alpha, int k, int replicas, int longLinks) {
        this.self = self;
        this.alpha = alpha;
        this.k = k;
        this.replicas = Math.max(1, replicas);
        this.longLinks = Math.max(0, longLinks);
        for (int i = 0; i < Hashing.M; i++) {
            buckets.add(new ArrayList<>());
        }
    }

    // ---------------------------------------------------------------- adhésion

    @Override
    public void join(Node bootstrap) {
        if (bootstrap == null || bootstrap == self) return;
        addContact(bootstrap);
        Message m = new Message(nextId(), self.getId(), bootstrap.getId(),
                MessageType.JOIN, String.valueOf(self.getId()));
        self.send(m);
    }

    private void handleJoin(Message msg) {
        Node joiner = self.getNetwork().getNode(Integer.parseInt(msg.getContent()));
        if (joiner != null) addContact(joiner);
        Message reply = new Message(nextId(), self.getId(), msg.getOrigin(),
                MessageType.JOIN_REPLY, String.valueOf(self.getId()));
        reply.setCorrelationId(msg.getId());
        self.send(reply);
    }

    private void addContact(Node n) {
        if (n == null || n == self) return;
        int idx = bucketIndex(n.getId());
        if (idx < 0 || idx >= longLinks) return;
        List<Node> bucket = buckets.get(idx);
        if (bucket.contains(n)) return;
        if (bucket.size() >= k) {
            bucket.remove(bucket.size() - 1); // éviction simplifiée (LRU naïf)
        }
        bucket.add(0, n);
    }

    /** Indice du bucket = position du premier bit différent avec self. */
    private int bucketIndex(int otherId) {
        int xor = self.getId() ^ otherId;
        if (xor == 0) return -1;
        return Hashing.M - 1 - (31 - Integer.numberOfLeadingZeros(xor));
    }

    private static int distance(int a, int b) { return a ^ b; }

    // ---------------------------------------------------------------- routage

    @Override
    public void lookup(int requesterId, String key) {
        int keyId = Hashing.hashKey(key);
        Message m = new Message(nextId(), self.getId(), requesterId,
                MessageType.GET, key + "|" + keyId);
        m.getHops().add(requesterId);
        LookupState st = new LookupState();
        st.keyId = keyId;
        pendingLookups.put(m.getCorrelationId(), st);
        System.out.println("  [kademlia] GET clé=" + keyId + " (hash de " + key + ")");
        launchAlpha(m.getCorrelationId());
    }

    /** Envoie la requête aux alpha contacts les plus proches pas encore interrogés. */
    private void launchAlpha(int correlationId) {
        LookupState st = pendingLookups.get(correlationId);
        if (st == null) return;
        List<Node> candidates = closestContacts(st.keyId, alpha + st.asked.size());
        int sent = 0;
        for (Node c : candidates) {
            if (sent >= alpha) break;
            if (st.asked.contains(c.getId())) continue;
            st.asked.add(c.getId());
            st.outstanding++;
            sent++;
            Message q = new Message(nextId(), self.getId(), c.getId(),
                    MessageType.GET, "lookup|" + st.keyId);
            q.setCorrelationId(correlationId);
            q.getHops().add(self.getId());
            self.send(q);
        }
        if (sent == 0 && st.outstanding == 0) finishLookup(correlationId);
    }

    private void finishLookup(int correlationId) {
        LookupState st = pendingLookups.remove(correlationId);
        if (st == null) return;
        lastLookupHops = st.hops;
        System.out.println("  [kademlia] GET clé=" + st.keyId
                + " valeur=" + (st.best == null ? "<absente>" : st.best)
                + " servie par nœud " + st.bestNode + " en " + st.hops + " sauts");
    }

    private List<Node> closestContacts(int targetId, int count) {
        Set<Node> all = new LinkedHashSet<>();
        for (List<Node> b : buckets) all.addAll(b);
        List<Node> list = new ArrayList<>(all);
        list.removeIf(n -> n.getId() == targetId);
        list.sort((a, b) -> Integer.compare(distance(a.getId(), targetId), distance(b.getId(), targetId)));
        return list.subList(0, Math.min(count, list.size()));
    }

    // ---------------------------------------------------------------- PUT / GET

    @Override
    public void put(String key, String value) {
        int keyId = Hashing.hashKey(key);
        List<Node> targets = closestContacts(keyId, replicas);
        if (targets.isEmpty()) {
            store.put(keyId, value);
            return;
        }
        for (Node t : targets) {
            Message m = new Message(nextId(), self.getId(), t.getId(),
                    MessageType.PUT, key + "|" + value + "|" + keyId);
            self.send(m);
        }
    }

    @Override
    public String get(String key) {
        int keyId = Hashing.hashKey(key);
        String local = store.get(keyId);
        if (local != null) return local;
        for (List<Node> b : buckets) {
            for (Node n : b) {
                Kademlia remote = (Kademlia) n.getDht();
                String v = remote.store.get(keyId);
                if (v != null) return v;
            }
        }
        return null;
    }

    private void respondToGet(Message m, int keyId) {
        String value = store.getOrDefault(keyId, "");
        Message reply = new Message(nextId(), self.getId(), m.getOrigin(),
                MessageType.GET_REPLY, value + "|" + keyId + "|" + self.getId());
        reply.setCorrelationId(m.getCorrelationId());
        reply.getHops().addAll(m.getHops());
        self.send(reply);
    }

    // ---------------------------------------------------------------- réception

    @Override
    public void handle(Message msg) {
        switch (msg.getType()) {
            case JOIN -> handleJoin(msg);
            case JOIN_REPLY -> {
                Node n = self.getNetwork().getNode(msg.getOrigin());
                addContact(n);
            }
            case FIND_SUCCESSOR, GET -> {
                String content = msg.getContent();
                int keyId = Integer.parseInt(content.substring(content.indexOf('|') + 1));
                addContact(self.getNetwork().getNode(msg.getOrigin()));
                // on renvoie nos meilleurs contacts + la valeur si on l'a
                StringBuilder sb = new StringBuilder();
                sb.append(store.getOrDefault(keyId, "")).append('|').append(keyId).append('|').append(self.getId());
                for (Node c : closestContacts(keyId, k)) {
                    sb.append('|').append(c.getId());
                }
                Message reply = new Message(nextId(), self.getId(), msg.getOrigin(),
                        MessageType.SUCCESSOR_FOUND, sb.toString());
                reply.setCorrelationId(msg.getCorrelationId());
                reply.getHops().addAll(msg.getHops());
                reply.getHops().add(self.getId());
                self.send(reply);
            }
            case SUCCESSOR_FOUND -> handleContactsReply(msg);
            case PUT -> {
                String[] p = msg.getContent().split("\\|", 3);
                int keyId = Integer.parseInt(p[2]);
                store.put(keyId, p[1]);
                addContact(self.getNetwork().getNode(msg.getOrigin()));
                Message ack = new Message(nextId(), self.getId(), msg.getOrigin(),
                        MessageType.PUT_REPLY, String.valueOf(keyId));
                ack.setCorrelationId(msg.getCorrelationId());
                self.send(ack);
            }
            case PUT_REPLY -> addContact(self.getNetwork().getNode(msg.getOrigin()));
            case GET_REPLY -> handleContactsReply(msg);
        }
    }

    /** Réponse à une requête : contacts proches + valeur éventuelle. */
    private void handleContactsReply(Message msg) {
        LookupState st = pendingLookups.get(msg.getCorrelationId());
        String[] p = msg.getContent().split("\\|");
        int keyId = Integer.parseInt(p[1]);
        // on apprend les contacts
        for (int i = 3; i < p.length; i++) {
            Node c = self.getNetwork().getNode(Integer.parseInt(p[i]));
            if (c != null) addContact(c);
        }
        if (st == null) return;
        st.hops = Math.max(st.hops, msg.getHops().size());
        st.outstanding--;
        if (!p[0].isEmpty() && st.best == null) {
            st.best = p[0];
            st.bestNode = Integer.parseInt(p[2]);
            store.putIfAbsent(keyId, p[0]);
        }
        // on relance vers de nouveaux contacts si on en a découvert
        if (st.outstanding <= 0) {
            int before = st.asked.size();
            launchAlpha(msg.getCorrelationId());
            LookupState cur = pendingLookups.get(msg.getCorrelationId());
            if (cur == null) return; // terminé dans launchAlpha
            if (cur.outstanding == 0 && cur.asked.size() == before) finishLookup(msg.getCorrelationId());
        }
    }

    @Override
    public void onLeaving() {
        // on confie nos clés au contact le plus proche de chacune
        for (Map.Entry<Integer, String> e : store.entrySet()) {
            List<Node> c = closestContacts(e.getKey(), 1);
            if (!c.isEmpty()) ((Kademlia) c.get(0).getDht()).store.putIfAbsent(e.getKey(), e.getValue());
        }
    }

    @Override
    public void onPeerRemoved(Node gone) {
        for (List<Node> b : buckets) b.remove(gone);
    }

    @Override
    public int lastLookupHops() { return lastLookupHops; }

    private int nextId() { return messageCounter.incrementAndGet(); }

    public Node getSelf() { return self; }
    public List<List<Node>> getBuckets() { return buckets; }
    public Map<Integer, String> getStore() { return store; }
    public int getAlpha() { return alpha; }
    public int getK() { return k; }

    @Override
    public String toString() {
        int contacts = buckets.stream().mapToInt(List::size).sum();
        return "Kademlia(id=" + self.getId() + ", contacts=" + contacts
                + ", clés=" + new java.util.TreeSet<>(store.keySet()) + ")";
    }
}
