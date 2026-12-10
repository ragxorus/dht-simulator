package dht.event;

/** Événement qui exécute une action arbitraire à l'instant voulu (scénarios issus du fichier de config). */
public class ActionEvent extends Event {
    private final String label;
    private final Runnable action;

    public ActionEvent(int start, String label, Runnable action) {
        super(start, 0);
        this.label = label;
        this.action = action;
    }

    @Override
    public void trigger() { action.run(); }

    @Override
    public String toString() { return "ActionEvent(" + label + " @" + start + ")"; }
}
