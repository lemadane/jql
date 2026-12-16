package io.github.lemadane.jql.mcp;

import io.github.lemadane.jql.*;
import io.github.lemadane.jql.ai.AgentQueryGateway.TablePolicy;
import io.modelcontextprotocol.modern.client.McpClient;
import io.modelcontextprotocol.modern.client.transport.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class McpServiceTest {
    @TempDir Path directory;
    static final String TOKEN_A = "a".repeat(48), TOKEN_B = "b".repeat(48);
    Jql db;
    McpService service;
    List<AccessFilter.Event> events = new CopyOnWriteArrayList<>();
    HttpClient http = HttpClient.newHttpClient();
    AtomicBoolean blockQuery = new AtomicBoolean();
    CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);

    @BeforeEach void setup() throws Exception {
        var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("mcp.db"));
        db = Jql.connect(source, new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 2, 5, null, event -> {
            if (blockQuery.get()) {
                entered.countDown();
                try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }));
        db.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT, tenant_id INTEGER, secret TEXT)");
        db.execute("INSERT INTO users VALUES (1, 'Alice', 7, 'hidden'), (2, 'Bob', 8, 'hidden'), (3, NULL, 7, 'hidden')");
        start(120, 2, 65536, 16384);
    }
    void start(int rate, int concurrency, int requestBytes, int responseBytes) throws Exception {
        if (service != null) service.close();
        var clients = List.of(client("tenant-a", TOKEN_A, 7, 2), client("tenant-b", TOKEN_B, 8, 1));
        service = new McpService(db, new ServiceConfig(0, requestBytes, responseBytes, concurrency, rate, 5,
                Set.of("127.0.0.1:*"), Set.of(), clients), events::add);
        service.start();
    }
    ServiceConfig.Client client(String id, String token, int tenant, int limit) {
        return new ServiceConfig.Client(id, HexFormat.of().formatHex(AccessFilter.sha256(token)), limit,
                Map.of("users", new TablePolicy(Set.of("id", "name"), Map.of("tenant_id", tenant))));
    }
    @AfterEach void cleanup() throws Exception {
        release.countDown(); blockQuery.set(false);
        if (service != null) service.close();
        db.close(); http.close();
    }
    String endpoint() { return "http://127.0.0.1:" + service.port() + "/mcp"; }
    Map<String, Object> arguments() { return Map.of("table", "users", "columns", List.of("id", "name"), "equals", Map.of(), "limit", 2); }
    String body(String method, String name, Object arguments) throws Exception {
        var params = new LinkedHashMap<String, Object>();
        params.put("_meta", Map.of("io.modelcontextprotocol/protocolVersion", "2026-07-28",
                "io.modelcontextprotocol/clientInfo", Map.of("name", "jql-test", "version", "1"),
                "io.modelcontextprotocol/clientCapabilities", Map.of()));
        if (name != null) { params.put("name", name); params.put("arguments", arguments); }
        return Json.MAPPER.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", params));
    }
    HttpResponse<String> post(String method, String name, Object arguments, String token) throws Exception {
        return send(body(method, name, arguments), method, name, token, null);
    }
    HttpResponse<String> send(String body, String method, String name, String token, String origin) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(endpoint())).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", "2026-07-28").header("Mcp-Method", method);
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (name != null) builder.header("Mcp-Name", name);
        if (origin != null) builder.header("Origin", origin);
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    com.fasterxml.jackson.databind.JsonNode result(HttpResponse<String> response) throws Exception {
        assertEquals(200, response.statusCode(), response.body());
        return Json.MAPPER.readTree(response.body()).get("result");
    }
    com.fasterxml.jackson.databind.JsonNode content(HttpResponse<String> response) throws Exception {
        var result = result(response);
        assertFalse(result.path("isError").asBoolean(), response.body());
        return Json.MAPPER.readTree(result.path("content").get(0).path("text").asText());
    }

    @Test void officialSdkClientDiscoversAndCallsToolsOverHttp() {
        var transport = HttpClientMcpTransport.builder(endpoint()).requestCustomizer(McpHttpRequestCustomizer.fromSync(
                (request, headers, context) -> headers.set("Authorization", "Bearer " + TOKEN_A))).build();
        var client = McpClient.sync(transport).build();
        assertEquals(List.of("2026-07-28"), client.discover().supportedVersions());
        assertEquals(3, client.tools().list().tools().size());
        assertFalse(Boolean.TRUE.equals(client.tool("jql_select").arguments(arguments()).call().isError()));
    }

    @Test void credentialsAreRequiredForEveryRequestAndNoTokensAppearInAudit() throws Exception {
        assertEquals(401, post("tools/list", null, null, null).statusCode());
        assertEquals(401, post("tools/list", null, null, "x".repeat(48)).statusCode());
        assertEquals(200, post("tools/list", null, null, TOKEN_A).statusCode());
        assertEquals(401, post("tools/list", null, null, null).statusCode());
        assertFalse(events.toString().contains(TOKEN_A));
        assertTrue(events.stream().anyMatch(event -> event.principal().equals("tenant-a")));
    }

    @Test void clientPoliciesAreIsolatedAndAdvertiseTheirOwnCaps() throws Exception {
        var rowsA = content(post("tools/call", "jql_select", arguments(), TOKEN_A)).get("rows");
        assertEquals(2, rowsA.size()); assertFalse(rowsA.toString().contains("Bob"));
        var requestB = new HashMap<>(arguments()); requestB.put("limit", 1);
        var rowsB = content(post("tools/call", "jql_select", requestB, TOKEN_B)).get("rows");
        assertEquals("Bob", rowsB.get(0).get("name").asText());
        var catalog = content(post("tools/call", "jql_discover", Map.of(), TOKEN_A));
        assertFalse(catalog.toString().contains("tenant_id")); assertFalse(catalog.toString().contains("secret"));
        var tools = result(post("tools/list", null, null, TOKEN_B)).get("tools");
        assertEquals(1, tools.get(1).path("inputSchema").path("properties").path("limit").path("maximum").asInt());
        assertEquals("no-store", post("tools/list", null, null, TOKEN_A).headers().firstValue("Cache-Control").orElseThrow());
    }

    @Test void malformedOrUnauthorizedRequestsCannotReachDatabase() throws Exception {
        for (var change : List.of(Map.of("columns", List.of("secret")), Map.of("equals", Map.of("tenant_id", 8)),
                Map.of("limit", 3), Map.of("limit", "1"), Map.of("sql", "DELETE FROM users"), Map.of("table", "users; DROP TABLE users"))) {
            var request = new HashMap<>(arguments()); request.putAll(change);
            assertTrue(result(post("tools/call", "jql_select", request, TOKEN_A)).path("isError").asBoolean());
        }
        assertEquals(400, send("{bad", "tools/call", "jql_select", TOKEN_A, null).statusCode());
        assertEquals(400, send(body("tools/list", null, null), "tools/call", null, TOKEN_A, null).statusCode());
        assertEquals(400, send("[]", "tools/list", null, TOKEN_A, null).statusCode());
        String duplicate = body("tools/list", null, null).replace("\"jsonrpc\":\"2.0\"", "\"jsonrpc\":\"2.0\",\"jsonrpc\":\"2.0\"");
        assertEquals(400, send(duplicate, "tools/list", null, TOKEN_A, null).statusCode());
        assertEquals(3, db.table("users").count());
    }

    @Test void originHostAndPayloadLimitsAreEnforced() throws Exception {
        assertEquals(403, send(body("tools/list", null, null), "tools/list", null, TOKEN_A, "https://evil.example").statusCode());
        start(120, 2, 1024, 4096);
        assertEquals(413, send(" ".repeat(2048), "tools/list", null, TOKEN_A, null).statusCode());
        var chunked = HttpRequest.newBuilder(URI.create(endpoint()))
                .header("Authorization", "Bearer " + TOKEN_A).header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream").header("Mcp-Method", "tools/list")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(new byte[2048]))).build();
        assertEquals(413, http.send(chunked, HttpResponse.BodyHandlers.ofString()).statusCode());
        var request = HttpRequest.newBuilder(URI.create(endpoint().replace("127.0.0.1", "localhost")))
                .header("Authorization", "Bearer " + TOKEN_A).POST(HttpRequest.BodyPublishers.ofString(body("tools/list", null, null)))
                .header("Content-Type", "application/json").build();
        assertEquals(421, http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test void rateLimitIsPerAuthenticatedClientAndResponseLimitDoesNotLeakPartialRows() throws Exception {
        start(1, 2, 65536, 16384);
        assertEquals(200, post("tools/list", null, null, TOKEN_A).statusCode());
        assertEquals(429, post("tools/list", null, null, TOKEN_A).statusCode());
        assertEquals(200, post("tools/list", null, null, TOKEN_B).statusCode());
        start(120, 2, 65536, 4096);
        db.table("users").where("id", 1).update(Map.of("name", "sensitive-value".repeat(1000)));
        var response = post("tools/call", "jql_select", arguments(), TOKEN_A);
        assertTrue(result(response).path("isError").asBoolean());
        assertTrue(response.body().length() < 4096); assertFalse(response.body().contains("sensitive-value"));
    }

    @Test void concurrencyAdmissionFailsFastWhileAQueryIsInFlight() throws Exception {
        start(120, 1, 65536, 16384); blockQuery.set(true);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> post("tools/call", "jql_select", arguments(), TOKEN_A));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(503, post("tools/list", null, null, TOKEN_B).statusCode());
            release.countDown(); assertEquals(200, first.get(5, TimeUnit.SECONDS).statusCode());
        }
    }

    @Test void queryFailuresAreSanitizedAndRecorded() throws Exception {
        db.execute("DROP TABLE users");
        var response = post("tools/call", "jql_select", arguments(), TOKEN_A);
        assertTrue(result(response).path("isError").asBoolean());
        assertTrue(response.body().contains("QUERY_FAILED")); assertFalse(response.body().contains("SQLException"));
        assertTrue(events.stream().anyMatch(event -> event.outcome().equals("TOOL_ERROR")));
    }

    @Test void configurationRejectsAmbiguousIdentitiesAndUnlimitedTimeouts() {
        var a = client("a", TOKEN_A, 7, 1);
        assertThrows(IllegalArgumentException.class, () -> new ServiceConfig(0, 1024, 4096, 1, 1, 0, Set.of("localhost"), Set.of(), List.of(a)));
        assertThrows(IllegalArgumentException.class, () -> new ServiceConfig(0, 1024, 4096, 1, 1, 5, Set.of("localhost"), Set.of(), List.of(a, a)));
        var window = new AccessFilter.Window();
        assertTrue(window.allow(1, System.nanoTime())); assertFalse(window.allow(1, System.nanoTime()));
        assertTrue(window.allow(1, System.nanoTime() + 61_000_000_000L));
    }
}
