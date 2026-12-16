package io.github.lemadane.jql.mcp;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;

final class AccessFilter implements Filter {
    /** Audit fields are server-owned; no headers, arguments, results or credentials are logged. */
    record Event(String principal, int status, String outcome, long elapsedNanos) {}
    private final ServiceConfig config;
    private final Consumer<Event> audit;
    private final Semaphore concurrent;
    private final Map<String, Window> windows = new HashMap<>();
    private final Map<String, byte[]> hashes = new LinkedHashMap<>();

    AccessFilter(ServiceConfig config, Consumer<Event> audit) {
        this.config = config; this.audit = audit;
        concurrent = new Semaphore(config.maxConcurrentRequests());
        for (var client : config.clients()) {
            hashes.put(client.id(), HexFormat.of().parseHex(client.tokenSha256()));
            windows.put(client.id(), new Window());
        }
    }

    @Override public void doFilter(ServletRequest incoming, ServletResponse outgoing, FilterChain chain) throws IOException, ServletException {
        var request = (HttpServletRequest) incoming;
        var response = (HttpServletResponse) outgoing;
        long start = System.nanoTime();
        String principal = "anonymous";
        String outcome = "REJECTED";
        boolean acquired = false;
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        try {
            if (!request.getRequestURI().equals("/mcp") || request.getQueryString() != null) { response.setStatus(404); return; }
            // Browser origins are denied unless explicitly provisioned. The SDK also checks Host/Origin.
            String origin = request.getHeader("Origin");
            if (origin != null && !config.allowedOrigins().contains(origin)) { response.setStatus(403); return; }
            var headers = Collections.list(request.getHeaders("Authorization"));
            if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")) { unauthorized(response); return; }
            String token = headers.getFirst().substring(7);
            if (token.length() < 32 || token.length() > 512) { unauthorized(response); return; }
            byte[] digest = sha256(token);
            String matched = null;
            for (var entry : hashes.entrySet()) if (MessageDigest.isEqual(entry.getValue(), digest)) matched = entry.getKey();
            if (matched == null) { unauthorized(response); return; }
            principal = matched;
            if (!windows.get(principal).allow(config.requestsPerMinute(), System.nanoTime())) {
                response.setHeader("Retry-After", "60"); response.setStatus(429); return;
            }
            if (!concurrent.tryAcquire()) { response.setHeader("Retry-After", "1"); response.setStatus(503); return; }
            acquired = true;
            if (request.getContentLengthLong() > config.maxRequestBytes()) { response.setStatus(413); return; }
            request.setAttribute("jql.principal", principal);
            var buffered = new BufferedResponse(response, config.maxResponseBytes());
            try {
                chain.doFilter(request, buffered);
                buffered.flushBuffer();
                byte[] body = buffered.body.toByteArray();
                outcome = response.getStatus() >= 400 ? "REJECTED" : "SUCCESS";
                if (body.length > 0 && response.getContentType() != null && response.getContentType().contains("json")) {
                    try {
                        var json = Json.MAPPER.readTree(body);
                        if (json.has("error") || json.path("result").path("isError").asBoolean()) outcome = "TOOL_ERROR";
                    } catch (IOException ignored) { outcome = "PROTOCOL_ERROR"; }
                }
                response.getOutputStream().write(body);
            } catch (ToolRepository.SizeLimitException exceeded) {
                response.resetBuffer(); response.setStatus(500); outcome = "RESPONSE_LIMIT";
            } catch (IOException | ServletException | RuntimeException failure) {
                response.resetBuffer(); response.setStatus(500); outcome = "FAILED";
            }
        } finally {
            if (acquired) concurrent.release();
            try { audit.accept(new Event(principal, response.getStatus(), outcome, System.nanoTime() - start)); }
            catch (RuntimeException ignored) { /* The query outcome is not changed by telemetry. */ }
        }
    }

    private static void unauthorized(HttpServletResponse response) {
        response.setStatus(401);
        response.setHeader("WWW-Authenticate", "Bearer realm=\"jql-mcp\"");
    }

    static byte[] sha256(String token) {
        try { return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    static final class Window {
        private long start = System.nanoTime();
        private int requests;
        synchronized boolean allow(int cap, long now) {
            if (now - start >= 60_000_000_000L) { start = now; requests = 0; }
            if (requests >= cap) return false;
            requests++; return true;
        }
    }

    private static final class BufferedResponse extends HttpServletResponseWrapper {
        final ToolRepository.LimitedOutput body;
        private PrintWriter writer;
        private final ServletOutputStream stream;
        BufferedResponse(HttpServletResponse response, int limit) {
            super(response); body = new ToolRepository.LimitedOutput(limit);
            stream = new ServletOutputStream() {
                @Override public boolean isReady() { return true; }
                @Override public void setWriteListener(WriteListener listener) { throw new UnsupportedOperationException(); }
                @Override public void write(int b) { body.write(b); }
                @Override public void write(byte[] bytes, int off, int len) { body.write(bytes, off, len); }
            };
        }
        @Override public ServletOutputStream getOutputStream() { return stream; }
        @Override public PrintWriter getWriter() {
            if (writer == null) writer = new PrintWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));
            return writer;
        }
        @Override public void flushBuffer() { if (writer != null) writer.flush(); }
        @Override public void sendError(int status) { setStatus(status); body.reset(); }
        @Override public void sendError(int status, String message) { sendError(status); }
        @Override public void setContentLength(int length) { /* Computed by the container after buffering. */ }
        @Override public void setContentLengthLong(long length) { /* Computed by the container after buffering. */ }
    }
}
