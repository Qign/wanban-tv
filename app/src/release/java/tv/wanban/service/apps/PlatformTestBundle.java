package tv.wanban.service.apps;
/** Release builds carry no bundled diagnostic app. */
public final class PlatformTestBundle {
    private PlatformTestBundle() { }
    public static void install(android.content.Context context) { }
}
