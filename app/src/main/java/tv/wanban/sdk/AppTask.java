package tv.wanban.sdk;
/** Cancelling suppresses delivery; completion may already have happened. */
public interface AppTask {
    void cancel();
    AppTask NONE = () -> { };
}
