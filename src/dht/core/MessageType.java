package dht.core;

/** Types de messages échangés entre nœuds. */
public enum MessageType {
    JOIN,          // demande d'adhésion à un nœud bootstrap
    JOIN_REPLY,    // réponse avec le prédécesseur et le successeur du nœud d'accueil
    PUT,           // stocke une clé
    PUT_REPLY,     // acquittement d'un PUT
    GET,           // recherche d'une clé
    GET_REPLY,     // réponse à un GET (trouvée ou non)
    FIND_SUCCESSOR, // recherche du successeur d'un identifiant (routage)
    SUCCESSOR_FOUND // réponse : identifiant du nœud successeur
}
