package tv.wanban.core.hall;

import android.graphics.Bitmap;
import tv.wanban.service.market.AppArtwork;
import tv.wanban.service.market.SourceIndex;

/** Resolves current channel presentation on every draw; no application-specific assets. */
final class DetailArtwork {
    interface Items { SourceIndex.Item get(String id); }
    private final Items items;
    private final AppArtwork artwork;
    DetailArtwork(Items items, AppArtwork artwork) {
        this.items = items; this.artwork = artwork;
    }
    int count(String id) {
        SourceIndex.Item item = items.get(id);
        return item == null ? 0 : item.screenshots.urls.size();
    }
    Bitmap image(String id, String version, int index, boolean full) {
        SourceIndex.Item item = items.get(id);
        if (item == null) return null;
        if (index == -1) return artwork.bitmap(item.coverUrl, item.coverUrlFallback, 1280);
        if (index < 0 || index >= item.screenshots.urls.size()) return null;
        return artwork.bitmap(item.screenshots.urls.get(index), item.screenshots.fallbacks.get(index), full ? 1920 : 512);
    }
}
