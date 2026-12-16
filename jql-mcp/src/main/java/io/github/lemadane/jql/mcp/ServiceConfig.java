package io.github.lemadane.jql.mcp;

import io.github.lemadane.jql.ai.AgentQueryGateway.TablePolicy;
import java.util.*;

/** Trusted deployment configuration. Bearer token hashes are SHA-256 hex, never plaintext. */
public record ServiceConfig(int port, int maxRequestBytes, int maxResponseBytes, int maxConcurrentRequests,
        int requestsPerMinute, int queryTimeoutSeconds, Set<String> allowedHosts,
        Set<String> allowedOrigins, List<Client> clients) {
    public ServiceConfig {
        if (port < 0 || port > 65535 || maxRequestBytes < 1024 || maxRequestBytes > 1048576
                || maxResponseBytes < 4096 || maxResponseBytes > 16777216
                || maxConcurrentRequests < 1 || maxConcurrentRequests > 32
                || requestsPerMinute < 1 || queryTimeoutSeconds < 1 || queryTimeoutSeconds > 300)
            throw new IllegalArgumentException("Invalid service limits");
        allowedHosts = Set.copyOf(allowedHosts);
        allowedOrigins = Set.copyOf(allowedOrigins);
        clients = List.copyOf(clients);
        if (allowedHosts.isEmpty() || clients.isEmpty()) throw new IllegalArgumentException("Hosts and clients are required");
        var ids = new HashSet<String>(); var hashes = new HashSet<String>();
        for (Client client : clients) {
            if (!ids.add(client.id()) || !hashes.add(client.tokenSha256()))
                throw new IllegalArgumentException("Duplicate client or token hash");
        }
    }
    /** One service identity and its complete, server-owned access policy. */
    public record Client(String id, String tokenSha256, int maxRows, Map<String, TablePolicy> tables) {
        public Client {
            if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}") || tokenSha256 == null
                    || !tokenSha256.matches("[a-f0-9]{64}") || maxRows < 1 || maxRows > 10000)
                throw new IllegalArgumentException("Invalid client configuration");
            tables = Map.copyOf(tables);
            if (tables.isEmpty()) throw new IllegalArgumentException("Client needs a table policy");
        }
    }
}
