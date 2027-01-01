package tv.wanban.core.hall;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.util.LruCache;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.*;

/** Local artwork manifest. Cache identity includes content, version and requested size. */
final class DetailArtwork {
    private final Context context;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArtworkSelection selection = new ArtworkSelection();
    void select(String id, String version) { selection.select(id, version); }
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Set<String> pending = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final Set<String> failed = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    static final String ID = "tv.wanban.zizhenmozhan";
    private static final String[] FILES = {"battleReg040.png", "battle040.png", "tacticReg040.png", "libReg040.png"};
    DetailArtwork(Context context, Runnable changed) { this.context = context; this.changed = changed; }
    int count(String id) { return ID.equals(id) ? FILES.length : 0; }
    Bitmap image(String id, String version, int index, boolean full) {
        if (!ID.equals(id) || index >= FILES.length) return null;
        String file = index == -2 ? "mozhan-troops.png" : index < 0 ? "mozhan-field.png" : FILES[index];
        int max = full ? 1920 : index < 0 ? 1280 : 512;
        String key = id + "@" + version + ":" + file + ":" + max;
        String ticket = ArtworkSelection.ticket(id, version);
        Bitmap ready = cache.get(key); if (ready != null) return ready;
        if (failed.contains(key) || !pending.add(key)) return null;
        pool.execute(() -> {
            Bitmap bitmap = null;
            String path = "detail-art/mozhan/" + file;
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
                try (InputStream in = context.getAssets().open(path)) { BitmapFactory.decodeStream(in, null, bounds); }
                BitmapFactory.Options opts = new BitmapFactory.Options(); opts.inSampleSize = 1;
                while (Math.max(bounds.outWidth, bounds.outHeight) / opts.inSampleSize > max * 1.5f) opts.inSampleSize *= 2;
                try (InputStream in = context.getAssets().open(path)) { bitmap = BitmapFactory.decodeStream(in, null, opts); }
            } catch (Exception ignored) { }
            if (bitmap != null) cache.put(key, bitmap); else failed.add(key);
            pending.remove(key);
            // Completion only invalidates. The next draw resolves current ID/version again, so stale work cannot install an old image.
            main.post(() -> { if (selection.accepts(ticket)) changed.run(); });
        });
        return null;
    }
}
