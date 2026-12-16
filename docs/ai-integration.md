# AI integration

Jql supports AI-assisted Java development and a restricted structured read interface.
`io.github.lemadane.jql.ai.AgentQueryGateway` has no AI-provider dependency. It is a
Java integration API. The optional [MCP service](mcp-service.md) now exposes it through
an authenticated HTTP endpoint with per-client policies and operational limits. Neither
layer is a natural-language SQL engine or a sandbox for executing generated Java.
Provider-neutral evaluation tooling is included; no model success-rate result is claimed.

## Configure trusted access

Use a database account with SELECT permission only on approved tables or views.
Authenticate the caller before constructing the policy. Keep the Jql handle and
credentials inside application code; expose only the gateway operations as tools.

```java
import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.JqlConfig;
import io.github.lemadane.jql.ai.AgentQueryGateway;
import io.github.lemadane.jql.ai.AgentQueryGateway.TablePolicy;
import io.github.lemadane.jql.ai.AgentQueryGateway.ReadRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;

// dataSource and authenticatedTenantId come from trusted application context.
var config = new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 4, 5, null);
try (var db = Jql.connect(dataSource, config)) {
    var gateway = new AgentQueryGateway(db, Map.of(
        "users", new TablePolicy(Set.of("id", "name"),
                                 Map.of("tenant_id", authenticatedTenantId))
    ), 100, event -> auditLogger.info(event.toString()));

    var approvedSchema = gateway.discover();
    var request = new ReadRequest("users", List.of("id", "name"),
                                  Map.of("name", "Alice"), 20);
    String placeholderSql = gateway.preview(request);
    List<Map<String, Object>> rows = gateway.select(request);
}
```

The snippet assumes application-provided `dataSource`, `authenticatedTenantId`, and
`auditLogger`, and an existing users table. The gateway does not close Jql. Use a
separate policy per authenticated scope; never accept policies or required filters
from the model. Approved views or database row-level permissions can provide stronger
isolation than application predicates alone.

## Tool contract

| Operation | Input | Result |
| --- | --- | --- |
| `discover()` | None | Approved table names and readable columns only |
| `preview(request)` | ReadRequest | Validated placeholder SQL; no query execution |
| `select(request)` | ReadRequest | At most the requested number of rows |

A request has this JSON-compatible shape; your tool framework deserializes it into
the Java record. Reject unknown properties and limit request size at that boundary.

```json
{
  "table": "users",
  "columns": ["id", "name"],
  "equals": {"name": "Alice"},
  "limit": 20
}
```

See [the request JSON Schema](agent-read-request.schema.json). Set its application
limit to the gateway cap when registering the tool. Discovery is an approved catalog,
not unrestricted database metadata introspection; it does not verify actual table
existence or report SQL types.

All selected and filtered columns must be allowlisted. Wildcards, aliases, raw SQL,
joins, expressions, writes and DDL are unavailable. Table and policy column names
must be simple identifiers, without schema qualification. All filters use equality
and are ANDed together. Null values become IS NULL. Filter values accept immutable
JSON scalars; nonfinite numbers, collections and mutable JDBC objects are rejected.
Mandatory policy predicates are always ANDed with request filters, including when
a caller supplies a conflicting value. Empty filter maps are allowed within the
approved table scope. There is no ordering or pagination contract in this first API.

Limits must be positive and no greater than the configured cap. This bounds returned
row count, not bytes, scan cost or execution time. Avoid exposing large-object columns;
set response byte limits and rate limits in the hosting application. Configure a
nonzero Jql timeout and appropriate pool limits. JDBC timeout/cancellation enforcement
remains driver-dependent; it is not a guaranteed wall-clock deadline.

## Auditing and errors

Each gateway operation emits an AuditEvent with operation, outcome, elapsed time,
and row count. Events contain no SQL, values, row contents or exception messages.
Rejected requests and database failures are included. Record-construction and JSON
validation failures occur before the gateway. The bundled MCP service audits these
at its HTTP boundary; custom adapters must do the same.
The application can associate an authenticated caller/correlation ID in the callback.
Callbacks must be thread-safe when the gateway is shared. Runtime exceptions from an
audit callback are ignored; use a reliable sink if durable auditing is required.

Database execution failures become `IllegalStateException("Agent query execution failed")`
without the original JDBC cause, which could contain secrets. Validation failures
use IllegalArgumentException (null record collections can raise NullPointerException).
Map these to stable tool error codes; do not expose stack traces. Existing core
QueryListener coverage outside this gateway is unchanged.

Database contents may contain prompt-injection text. Return them as untrusted tool
data and keep instructions separate. The gateway does not authenticate users, sandbox
models, or control what a model does with returned data.

## Verification

`AgentQueryGatewayTest` exercises real SQLite reads, tenant isolation, hidden-column
rejection, identifier and value injection attempts, limits, nulls, immutable policy
snapshots, audit events and sanitized failures. It also renders bounded queries for
SQLite, PostgreSQL, MySQL and Oracle without connecting to those servers. These are
API/security regression tests, not model-quality measurements or proof of live-server
behavior. Run real-server and model-specific evaluations before making broader claims.
