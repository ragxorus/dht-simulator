package dht.event;

/** Événement horodaté traité par le simulateur (temps logique entier). */
public abstract class Event implements Comparable<Event> {
    protected int start;
    protected int duration;
    /** Ordre d'insertion : départage les événements simultanés de façon déterministe. */
    private long sequence;

    protected Event(int start, int duration) {
        this.start = start;
        this.duration = duration;
    }

    public abstract void trigger();

    public int getStart() { return start; }
    public int getDuration() { return duration; }
    public int getEnd() { return start + duration; }

    void setSequence(long sequence) { this.sequence = sequence; }

    @Override
    public int compareTo(Event other) {
        int c = Integer.compare(this.start, other.start);
        return c != 0 ? c : Long.compare(this.sequence, other.sequence);
    }
}
