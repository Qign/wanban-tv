package tv.wanban.service.apps;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tv.wanban.sdk.HttpRequest;
import tv.wanban.sdk.HttpResponse;

/** Host-managed HTTP transport. HTTP errors remain normal responses. */
final class AppHttp {
    static final int MAX_BYTES = 1024 * 1024;
    private AppHttp() { }

    static HttpResponse execute(HttpRequest request, AppSession.Job job) throws IOException {
        if (request == null) throw new IOException("INVALID_REQUEST");
        String method = request.method;
        if (!"GET".equals(method) && !"POST".equals(method)) throw new IOException("INVALID_METHOD");
        byte[] body = request.body();
        if (body.length > MAX_BYTES) throw new IOException("REQUEST_TOO_LARGE");
        URL url = checkedUrl(request.url);
        boolean forwardHeaders = true;
        for (int redirect = 0; redirect <= 5; redirect++) {
            job.check();
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            job.connection = conn;
            try {
                job.check();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(request.timeoutMs);
                conn.setReadTimeout(request.timeoutMs);
                conn.setRequestMethod(method);
                if (forwardHeaders) for (Map.Entry<String, String> header : request.headers.entrySet()) {
                    String key = header.getKey(), value = header.getValue();
                    if (key == null || value == null || key.contains("\r") || key.contains("\n")
                            || value.contains("\r") || value.contains("\n")) throw new IOException("INVALID_HEADER");
                    conn.setRequestProperty(key, value);
                }
                if ("POST".equals(method)) {
                    conn.setDoOutput(true);
                    conn.setFixedLengthStreamingMode(body.length);
                    try (OutputStream out = conn.getOutputStream()) { job.check(); out.write(body); }
                }
                int status = conn.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    if (redirect == 5) throw new IOException("TOO_MANY_REDIRECTS");
                    String location = conn.getHeaderField("Location");
                    if (location == null) throw new IOException("INVALID_REDIRECT");
                    URL next = checkedUrl(new URL(url, location).toString());
                    if ("https".equals(url.getProtocol()) && "http".equals(next.getProtocol()))
                        throw new IOException("REDIRECT_DOWNGRADE");
                    if (!url.getProtocol().equals(next.getProtocol()) || !url.getHost().equalsIgnoreCase(next.getHost())
                            || url.getPort() != next.getPort()) forwardHeaders = false;
                    if (status == 303 || ((status == 301 || status == 302) && "POST".equals(method))) {
                        method = "GET"; body = new byte[0];
                    }
                    url = next;
                    continue;
                }
                if (conn.getContentLength() > MAX_BYTES) throw new IOException("RESPONSE_TOO_LARGE");
                Map<String, String> headers = new LinkedHashMap<>();
                for (Map.Entry<String, List<String>> header : conn.getHeaderFields().entrySet())
                    if (header.getKey() != null && header.getValue() != null)
                        headers.put(header.getKey(), join(header.getValue()));
                InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                byte[] response = new byte[0];
                if (stream != null) try (InputStream in = stream) { response = read(in, job); }
                job.check();
                return new HttpResponse(status, headers, response);
            } finally { conn.disconnect(); job.connection = null; }
        }
        throw new IOException("TOO_MANY_REDIRECTS");
    }

    private static URL checkedUrl(String value) throws IOException {
        if (value == null) throw new IOException("INVALID_URL");
        URL url = new URL(value);
        if ((!"http".equals(url.getProtocol()) && !"https".equals(url.getProtocol()))
                || url.getHost().isEmpty() || url.getUserInfo() != null) throw new IOException("INVALID_URL");
        return url;
    }

    static byte[] read(InputStream in, AppSession.Job job) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) != -1) {
            job.check();
            if (out.size() + count > MAX_BYTES) throw new IOException("RESPONSE_TOO_LARGE");
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    private static String join(List<String> values) {
        StringBuilder out = new StringBuilder();
        for (String value : values) { if (out.length() > 0) out.append(", "); out.append(value); }
        return out.toString();
    }
}
