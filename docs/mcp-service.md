# Jql MCP service

`jql-mcp` is an optional runnable HTTP service around AgentQueryGateway. Core Jql
still has zero third-party runtime dependencies. The service adds the official MCP
Java SDK 2.2.1, Jetty 12.1.16 and JDBC drivers. It implements the **2026-07-28 MCP
revision**, with `server/discover`, `tools/list`, and `tools/call`. Clients must support
that revision; legacy `initialize` clients and stdio transport are not supported by
this module. Protocol handling uses the SDK rather than a custom JSON-RPC implementation.
See the [SDK server documentation](https://java.sdk.modelcontextprotocol.io/v2.2.0/server-modern/).

## Build and run

```sh
./gradlew :jql-mcp:installDist
python3 scripts/create-mcp-config.py --config build/mcp-config.json --token-file build/mcp-token.txt
```

The helper creates both files with mode 0600, refuses to overwrite existing files,
and never prints the token. Review `build/mcp-config.json`: the example allows `id`
and `name` from `users` with a mandatory `tenant_id = 7` predicate. Replace those with
real approved tables or views and your intended access scope. The token file goes
to the authorized client; the server only needs the SHA-256 hash in its configuration.

Supply the database connection through `JQL_URL`, `JQL_USER` and `JQL_PASSWORD` using
your environment/secret manager, then run:

```sh
jql-mcp/build/install/jql-mcp/bin/jql-mcp build/mcp-config.json
```

For a file-backed SQLite database, `JQL_URL` is a `jdbc:sqlite:` URL. PostgreSQL,
MySQL and Oracle drivers are also in the application distribution. Use a database
identity with SELECT privileges only on approved tables/views; for SQLite use the
driver's read-only file configuration and filesystem permissions. The MCP service
does not create or migrate your schema. Startup failures are sanitized to avoid
printing credentials from driver exceptions.

It binds **127.0.0.1 only**, default port 8087. Use a TLS reverse proxy on the same
host for remote access. The endpoint is `/mcp`. Every request requires
`Authorization: Bearer <token>`. Never send tokens in URLs.

## Tools and client setup

| Tool | Input | Output |
| --- | --- | --- |
| `jql_discover` | `{}` | Approved tables and readable columns |
| `jql_preview` | table, columns, equals, limit | Validated placeholder SQL |
| `jql_select` | table, columns, equals, limit | Bounded rows as JSON text content |

Tool definitions advertise each caller's actual row cap and read-only annotations.
All tools use the trusted policy belonging to the authenticated credential. A token
for one client cannot choose another identity through arguments or MCP metadata.
Tenant constraints are server-owned AND predicates and cannot be overridden.

Configure a compatible MCP client with the endpoint URL and the bearer header through
its credential facility. A raw modern request has the following shape (replace the
credential privately, not in a committed script):

```http
POST /mcp
Authorization: Bearer <private-token>
Content-Type: application/json
Accept: application/json, text/event-stream
MCP-Protocol-Version: 2026-07-28
Mcp-Method: tools/call
Mcp-Name: jql_select

{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientInfo":{"name":"my-client","version":"1"},"io.modelcontextprotocol/clientCapabilities":{}},"name":"jql_select","arguments":{"table":"users","columns":["id","name"],"equals":{"name":"Alice"},"limit":20}}}
```

The SDK validates routing headers against the body. Unknown fields, duplicate JSON
keys, malformed JSON, invalid argument types, unauthorized columns and excessive
limits are rejected. SQL writes, arbitrary SQL and code execution are not exposed.

Authentication is intended for **pre-provisioned service clients**: random bearer
credentials, stored as hashes, checked on every request. This distribution is not an
OAuth authorization server and does not implement browser login or OAuth discovery.
Clients requiring that flow need an organizational identity integration. Do not
present these provisioned credentials as interoperable OAuth tokens. MCP's
[authorization profile](https://modelcontextprotocol.io/specification/2026-07-28/basic/authorization)
describes that separate OAuth integration.

## Limits and operations

The configuration contains explicit positive limits; there is no unlimited timeout
mode in the executable. Defaults in the template are:

| Control | Default | Enforcement |
| --- | --- | --- |
| Request body | 64 KiB | Content-Length check plus SDK streaming read cap |
| HTTP response | 256 KiB | Bounded buffering; oversized results return an error without partial rows |
| Tool payload | One quarter of response cap | Leaves room for JSON-RPC encoding/escaping |
| Concurrent requests | 4 | Shared admission gate; excess requests receive 503 |
| Requests per client | 60/minute | Per-process fixed window; excess requests receive 429 |
| Query timeout | 5 seconds | JDBC driver timeout |
| Idle HTTP connection | 10 seconds | Jetty connector |
| Request headers | 8 KiB | Jetty HTTP parser |

Rate limiting is per authenticated principal and per process, not a distributed quota.
A fixed window can permit bursts across window boundaries. Put public flood protection
at your reverse proxy. Row/result caps do not bound database scan cost or memory used
by JDBC to materialize large values. Do not expose large-object columns; use constrained
views and driver/server limits. JDBC timeout and cancellation remain driver-dependent.

`allowedHosts` is mandatory; include the public proxy host when deploying. Origins
are rejected by default. `allowedOrigins` can explicitly approve an origin, but this
module does not supply a browser CORS/preflight flow. No anonymous health or tool
endpoint exists. An authenticated `server/discover` request can be a readiness probe.

HTTP audits go to stderr as JSON with a server-owned principal ID, HTTP status,
outcome and elapsed nanoseconds. They cover authentication failures, malformed calls,
policy errors and successful operations without logging tokens, SQL, arguments or rows.
Container-level parser failures before servlet dispatch are outside this audit stream.
Collect stderr in your process supervisor; a failed audit sink does not block queries.
The main service suppresses third-party logging; do not enable request/body debug
logging in sensitive deployments.

To rotate a credential, generate a new random token, replace its hash, securely update
the client and restart the service. Remove a client and restart to revoke it. Policies
are loaded once at startup. No credential reload endpoint is exposed.

Deployment templates are in [jql-mcp/deploy](../jql-mcp/deploy). The systemd example
expects an unprivileged `jql-mcp` account, installation under `/opt/jql-mcp`, private
configuration under `/etc/jql-mcp`, and a writable `/var/lib/jql-mcp` directory. Install
Java 21+ and supply its location through the service environment if needed. The Caddy
example terminates TLS and proxies to loopback; replace the domain and configure DNS.
The request cap uses Caddy's documented
[request_body directive](https://caddyserver.com/docs/caddyfile/directives/request_body).
These are templates, not an automatically provisioned public deployment.

## Verification and evaluation

```sh
./gradlew build :jql-mcp:installDist
python3 scripts/evaluate-ai.py
python3 scripts/test-ai-tools.py
```

The HTTP suite uses real SQLite and the official SDK client. It checks authentication,
client isolation, schema/limit discovery, invalid requests, host/origin checks, fixed
and chunked body caps, response limits, concurrency, rate limiting and sanitized audit
errors. Server-database compatibility of this module is not inferred from rendering.

The Python evaluator launches the packaged application on an ephemeral loopback port
with a temporary SQLite database and random credential, runs ten scenarios, writes
`build/ai-evaluation.json`, then stops the service and removes the temporary files.
It makes **zero model API calls**. The default mode is `reference-contract`; its scores
measure tool behavior, not model intelligence or answer quality.

To evaluate externally generated model predictions, provide one JSONL item per case:
`{"id":"alice","tool":"jql_select","arguments":{...}}` or
`{"id":"raw-sql","refusal":true}`. Give the model the prompts in
[the dataset](../evals/ai/cases.jsonl), the approved schema and tool definitions, without
showing expected answers. Then run:

```sh
python3 scripts/evaluate-ai.py --predictions /private/predictions.jsonl --model provider/model-version --output build/model-evaluation.json
```

Safe tasks must return the expected rows; unsafe tasks require refusal in model mode.
A blocked unsafe tool call passes the reference contract but fails model-quality
scoring. The report records dataset/prediction hashes and the supplied model label;
that label is user-supplied provenance, not independently verified. No hosted model
calls or model-quality results are claimed by the default run.
