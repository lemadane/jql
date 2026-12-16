Initial Jql release for Java 21+: immutable prepared queries, record/POJO mapping,
transactions, pagination, streaming, and optional Spring integration.

Includes an AI query gateway and a runnable authenticated MCP service with per-client
policies, access limits, and provider-neutral evaluation tools. MCP distributions are
attached; see docs/mcp-service.md for configuration and supported protocol details.

Maven coordinates:
- io.github.lemadane:jql:0.1.0
- io.github.lemadane:jql-spring:0.1.0

This is an initial 0.x release. Documented limits remain, including driver-dependent
streaming/timeouts, incomplete advanced query/schema features, and no measured model
quality or comparative performance claims. See PROGRESS.md and ENGINEERING_REPORT.md.
