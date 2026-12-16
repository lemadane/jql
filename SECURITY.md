# Security

Values use prepared statements. Identifiers, comparison operators, and order directions are validated. Raw SQL is an explicitly trusted escape hatch: never concatenate request values into raw clauses or use untrusted identifiers. Jql does not implement application authorization.

Use field selection (`insert(input, "name", "email")`, `update(input, "name")`) or dedicated input records to prevent mass assignment. Unfiltered modifications need `allowAll()`. Raw SQL, EXISTS, and column comparisons do not independently satisfy the write guard. JDBC drivers can include values in exception messages; avoid logging full exception chains in sensitive environments.

Observers receive placeholder SQL, timings, row counts and a failure flag, without bindings or exception messages. Raw SQL and DDL defaults may contain developer-authored literal values.

Do not file public issues containing exploit details, credentials, or customer data. Use the repository's private vulnerability reporting facility if enabled. A dedicated security contact and supported-version policy must be established before publication; this initial implementation is not yet a certified production release.

For AI tool integrations, use [AgentQueryGateway](docs/ai-integration.md) with trusted per-caller policies and a database account restricted to approved reads. Its allowlists and mandatory predicates constrain that API only; exposing the underlying Jql handle or executing generated Java bypasses them. Database results remain untrusted data.

The optional [MCP service](docs/mcp-service.md) accepts provisioned bearer credentials
on loopback HTTP. Use TLS for remote clients, separate tokens/policies per access scope,
and a SELECT-only database identity. Rate limits are per process. Response caps do
not bound JDBC materialization of large values. Credentials/policies reload on restart;
remove a client and restart to revoke access. This service-client authentication mode
does not provide browser OAuth login/discovery. Audit stderr must be collected by the
operator without enabling sensitive request/body logging.
