package dht.event;

/** Événement horodaté traité par le simulateur (temps logique entier). */
public abstract class Event implements Comparable<Event> {
    protected int start;
    protected int duration;

    protected Event(int start, int duration) {
        this.start = start;
        this.duration = duration;
    }

    public abstract void trigger();

    public int getStart() { return start; }
    public int getDuration() { return duration; }
    public int getEnd() { return start + duration; }

    @Override
    public int compareTo(Event other) {
        return Integer.compare(this.start, other.start);
    }
}
