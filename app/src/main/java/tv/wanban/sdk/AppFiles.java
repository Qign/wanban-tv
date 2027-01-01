package tv.wanban.sdk;
/** Application-ID scoped, asynchronous data/cache files. No filesystem paths escape. */
public interface AppFiles {
    String DATA = "data", CACHE = "cache";
    AppTask read(String area, String path, AppCallback<byte[]> callback);
    AppTask write(String area, String path, byte[] data, AppCallback<Boolean> callback);
    AppTask delete(String area, String path, AppCallback<Boolean> callback);
    AppTask size(String area, AppCallback<Long> callback);
    AppTask clearCache(AppCallback<Boolean> callback);
}
