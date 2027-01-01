package tv.wanban.sdk;
/** Main-thread completion. error is null on success. */
public interface AppCallback<T> { void onResult(T value, String error); }
