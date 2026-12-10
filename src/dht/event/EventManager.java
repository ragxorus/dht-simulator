package dht.event;

import java.util.PriorityQueue;

/** File d'événements ordonnée par temps logique croissant (FIFO à temps égal). */
public class EventManager {
    private final PriorityQueue<Event> events = new PriorityQueue<>();
    private int currentTime = 0;
    private long counter = 0;

    public void schedule(Event event) {
        event.setSequence(counter++);
        events.add(event);
    }

    public boolean hasNext() { return !events.isEmpty(); }

    /** Dépile le prochain événement et fait avancer l'horloge. */
    public Event next() {
        Event e = events.poll();
        if (e != null) {
            currentTime = Math.max(currentTime, e.getStart());
        }
        return e;
    }

    public int getCurrentTime() { return currentTime; }
    public void setCurrentTime(int currentTime) { this.currentTime = currentTime; }
    public int size() { return events.size(); }
}
