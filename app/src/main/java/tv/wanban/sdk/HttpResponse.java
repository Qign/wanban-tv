package tv.wanban.sdk;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
public final class HttpResponse {
    public final int status;
    public final Map<String, String> headers;
    private final byte[] body;
    public HttpResponse(int status, Map<String, String> headers, byte[] body) {
        this.status = status;
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        this.body = body.clone();
    }
    public byte[] body() { return body.clone(); }
    public String text() { return new String(body, StandardCharsets.UTF_8); }
}
