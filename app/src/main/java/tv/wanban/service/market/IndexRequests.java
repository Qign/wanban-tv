package tv.wanban.service.market;

import java.io.File;
import java.io.IOException;

/** 每次切源或重新检查都换一张凭据。仅最终 rename 与切换互斥，写临时文件不阻塞界面。 */
public final class IndexRequests {
    public static final class Request {
        public final String id;
        public final String manifest;
        public final File cache;

        private Request(String id, String manifest, File cache) {
            this.id = id;
            this.manifest = manifest;
            this.cache = cache;
        }
    }

    private volatile Request current;

    public synchronized Request begin(String id, String manifest, File cache) {
        return current = new Request(id, manifest, cache);
    }

    public synchronized void cancel() { current = null; }

    public boolean accepts(Request request) { return request != null && request == current; }

    public boolean save(Request request, String text) throws IOException {
        if (!accepts(request)) return false;
        File tmp = AtomicText.stage(request.cache, text);
        try {
            synchronized (this) {
                return accepts(request) && AtomicText.replace(tmp, request.cache);
            }
        } finally {
            tmp.delete();
        }
    }
}
