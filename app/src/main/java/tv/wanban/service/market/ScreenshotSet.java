package tv.wanban.service.market;

import java.util.*;

/** Optional channel presentation metadata; invalid images never reject the application. */
public final class ScreenshotSet {
    public static final ScreenshotSet EMPTY = new ScreenshotSet(Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
    public final List<String> paths, urls, fallbacks;
    private ScreenshotSet(List<String> paths, List<String> urls, List<String> fallbacks) {
        this.paths = Collections.unmodifiableList(paths);
        this.urls = Collections.unmodifiableList(urls);
        this.fallbacks = Collections.unmodifiableList(fallbacks);
    }
    static ScreenshotSet parse(Object raw, String repo, String proxy, boolean channel, List<String> warnings) {
        if (raw == null) return EMPTY;
        if (!(raw instanceof List)) { warnings.add("ignored invalid screenshots"); return EMPTY; }
        List<String> paths = new ArrayList<>(), urls = new ArrayList<>(), fallbacks = new ArrayList<>();
        for (Object value : (List<?>) raw) {
            if (!(value instanceof String)) { warnings.add("ignored non-string screenshot"); continue; }
            String path = ((String) value).trim();
            String[] resolved = SourceIndex.imageUrls(path, repo, proxy, channel);
            if (resolved[0].isEmpty() || paths.contains(path) || fallbacks.contains(resolved[1])) { warnings.add("ignored invalid or duplicate screenshot"); continue; }
            if (paths.size() == 4) { warnings.add("ignored screenshots beyond four"); break; }
            paths.add(path); urls.add(resolved[0]); fallbacks.add(resolved[1]);
        }
        return new ScreenshotSet(paths, urls, fallbacks);
    }
}
