package dht.core;

import java.util.ArrayList;
import java.util.List;

/** Un message qui circule dans le réseau simulé. */
public class Message {
    private final int id;
    private final int origin;
    private final int destination;
    private final MessageType type;
    private final String content;
    /** Nœuds déjà traversés (diagnostic / détection de boucles). */
    private final List<Integer> hops = new ArrayList<>();
    /** Identifiant de la requête d'origine, pour rattacher une réponse à sa question. */
    private int correlationId;

    public Message(int id, int origin, int destination, MessageType type, String content) {
        this.id = id;
        this.origin = origin;
        this.destination = destination;
        this.type = type;
        this.content = content;
        this.correlationId = id;
    }

    public int getId() { return id; }
    public int getOrigin() { return origin; }
    public int getDestination() { return destination; }
    public MessageType getType() { return type; }
    public String getContent() { return content; }
    public List<Integer> getHops() { return hops; }
    public int getCorrelationId() { return correlationId; }

    public void setCorrelationId(int correlationId) { this.correlationId = correlationId; }

    @Override
    public String toString() {
        return "Message#" + id + " " + type + " " + origin + "->" + destination
                + " content=" + content + " hops=" + hops;
    }
}
