package tv.wanban.sdk;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
/** Immutable bounded HTTP request. Body and headers are copied. */
public final class HttpRequest {
    public final String url, method;
    public final Map<String, String> headers;
    public final int timeoutMs;
    private final byte[] body;
    public HttpRequest(String url) { this(url, "GET", null, null, 15000); }
    public HttpRequest(String url, String method, Map<String, String> headers, byte[] body, int timeoutMs) {
        this.url = url; this.method = method == null ? "GET" : method;
        this.headers = Collections.unmodifiableMap(headers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(headers));
        this.body = body == null ? new byte[0] : body.clone();
        this.timeoutMs = Math.max(1000, Math.min(30000, timeoutMs));
    }
    public byte[] body() { return body.clone(); }
}
