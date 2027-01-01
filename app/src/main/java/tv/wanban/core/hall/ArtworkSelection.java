package tv.wanban.core.hall;

/** A delayed image completion may refresh only the content/version still being displayed. */
final class ArtworkSelection {
    private volatile String current = "";
    static String ticket(String id, String version) { return id == null ? "" : id + "\n" + (version == null ? "" : version); }
    void select(String id, String version) { current = ticket(id, version); }
    boolean accepts(String ticket) { return !ticket.isEmpty() && ticket.equals(current); }
}
