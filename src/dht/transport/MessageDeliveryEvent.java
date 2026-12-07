package dht.transport;

import dht.core.Message;
import dht.core.Network;
import dht.core.Node;
import dht.event.Event;

/** Livraison d'un message à son nœud destinataire à l'instant {@code start}. */
public class MessageDeliveryEvent extends Event {
    private final Message message;
    private final Network network;

    public MessageDeliveryEvent(int start, Message message, Network network) {
        super(start, 0);
        this.message = message;
        this.network = network;
    }

    @Override
    public void trigger() {
        Node target = network.getNode(message.getDestination());
        if (target == null) {
            System.out.println("  [event] message perdu : nœud " + message.getDestination() + " inconnu");
            return;
        }
        message.getHops().add(target.getId());
        target.receive(message);
    }

    public Message getMessage() { return message; }
}
