package dht.transport;

import dht.core.Message;
import dht.core.Network;
import dht.event.EventManager;

import java.util.Random;

/** Couche transport : latence et perte de messages. */
public class TransportLayer {
    private final int latency;
    private final double jitter;   // 0.0 = pas de variation, 1.0 = ±100 %
    private final double lossRate; // probabilité de perte d'un message
    private final Random random;
    private final EventManager eventManager;
    private final Network network;

    public TransportLayer(int latency, double jitter, double lossRate, long seed,
                          EventManager eventManager, Network network) {
        this.latency = latency;
        this.jitter = jitter;
        this.lossRate = lossRate;
        this.random = new Random(seed);
        this.eventManager = eventManager;
        this.network = network;
    }

    public void send(Message msg) {
        if (random.nextDouble() < lossRate) {
            System.out.println("  [transport] t=" + eventManager.getCurrentTime()
                    + " message perdu " + msg.getType() + " " + msg.getOrigin() + "->" + msg.getDestination());
            return;
        }
        int delay = (int) Math.round(latency * (1.0 + (random.nextDouble() * 2 - 1) * jitter));
        delay = Math.max(1, delay);
        eventManager.schedule(new MessageDeliveryEvent(eventManager.getCurrentTime() + delay, msg, network));
    }
}
