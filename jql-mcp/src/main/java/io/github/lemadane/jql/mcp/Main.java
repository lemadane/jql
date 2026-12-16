package io.github.lemadane.jql.mcp;

import io.github.lemadane.jql.*;
import javax.sql.DataSource;
import java.io.PrintWriter;
import java.nio.file.*;
import java.sql.*;
import java.util.logging.Logger;

/** Runnable service. Credentials are supplied only through the process environment. */
public final class Main {
    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IllegalArgumentException();
            ServiceConfig config;
            try (var input = Files.newInputStream(Path.of(args[0]))) {
                byte[] bytes = input.readNBytes(1048577);
                if (bytes.length > 1048576) throw new IllegalArgumentException();
                config = Json.MAPPER.readValue(bytes, ServiceConfig.class);
            }
            String url = System.getenv("JQL_URL");
            if (url == null || url.isBlank()) throw new IllegalArgumentException();
            var source = new DriverSource(url, System.getenv("JQL_USER"), System.getenv("JQL_PASSWORD"));
            var db = Jql.connect(source, new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL,
                    config.maxConcurrentRequests(), config.queryTimeoutSeconds(), null));
            var service = new McpService(db, config, event -> {
                try { System.err.println(Json.MAPPER.writeValueAsString(event)); }
                catch (Exception ignored) { System.err.println("Audit serialization failed"); }
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { service.close(); } catch (Exception ignored) {}
                db.close();
            }));
            service.start();
            System.err.println("Jql MCP listening on 127.0.0.1:" + service.port() + "/mcp");
            service.join();
        } catch (Exception failure) {
            // Configuration/driver exceptions can contain credentials. Never print their details.
            System.err.println("Jql MCP startup failed. Check the configuration, JQL_URL, credentials and port.");
            System.exit(1);
        }
    }

    private record DriverSource(String url, String user, String password) implements DataSource {
        @Override public Connection getConnection() throws SQLException {
            return user == null ? DriverManager.getConnection(url) : DriverManager.getConnection(url, user, password);
        }
        @Override public Connection getConnection(String username, String secret) throws SQLException { return DriverManager.getConnection(url, username, secret); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter writer) { throw new UnsupportedOperationException(); }
        @Override public void setLoginTimeout(int seconds) { throw new UnsupportedOperationException(); }
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() throws SQLFeatureNotSupportedException { throw new SQLFeatureNotSupportedException(); }
        @Override public <T> T unwrap(Class<T> type) throws SQLException { throw new SQLException("Not a wrapper"); }
        @Override public boolean isWrapperFor(Class<?> type) { return false; }
    }
}
