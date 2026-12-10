package dht.core;

/** Contrat commun à toutes les variantes d'overlay (Chord, Kademlia...). */
public interface DHT {
    /** Rejoint le réseau via un nœud de bootstrap (déjà membre). */
    void join(Node bootstrap);

    /** Demande le lookup de la clé à {@code requesterId} ; la réponse arrive de façon asynchrone. */
    void lookup(int requesterId, String key);

    /** Stocke une valeur sous une clé, sur le nœud responsable. */
    void put(String key, String value);

    /** Recherche une clé ; retourne la valeur ou {@code null}. */
    String get(String key);

    /** Traite un message entrant. */
    void handle(Message msg);

    /** Nombre de sauts effectués par le dernier lookup terminé (statistique). */
    int lastLookupHops();

    /** Appelé sur un nœud qui quitte proprement le réseau : il passe la main avant de partir. */
    default void onLeaving() {}

    /** Appelé sur chaque nœud restant quand {@code gone} a disparu (départ ou panne détectée). */
    default void onPeerRemoved(Node gone) {}

    /** Un tour de maintenance (stabilisation, rafraîchissement des tables). */
    default void stabilize() {}
}
