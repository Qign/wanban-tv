package tv.wanban.sdk;
/** One application-owned pause-menu action; IDs must be nonempty and unique. */
public final class PauseAction {
    public final String id, label;
    public final boolean enabled;
    public PauseAction(String id, String label) { this(id, label, true); }
    public PauseAction(String id, String label, boolean enabled) {
        this.id = id; this.label = label; this.enabled = enabled;
    }
}
