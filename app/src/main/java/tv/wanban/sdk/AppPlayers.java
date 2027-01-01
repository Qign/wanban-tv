package tv.wanban.sdk;
/** P1..P4 bindings belong to this run. IDs are connection-local, not hardware IDs.
 * One device per slot and one slot per device. Disconnection releases the slot. */
public interface AppPlayers {
    boolean bind(int player, int deviceId);
    void unbind(int player);
    int playerFor(int deviceId);
    AppController[] controllers();
}
