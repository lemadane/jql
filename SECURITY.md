# Security

Values use prepared statements. Identifiers, comparison operators, and order directions are validated. Raw SQL is an explicitly trusted escape hatch: never concatenate request values into raw clauses or use untrusted identifiers. Jql does not implement application authorization.

Use field selection (`insert(input, "name", "email")`, `update(input, "name")`) or dedicated input records to prevent mass assignment. Unfiltered modifications need `allowAll()`. Raw SQL, EXISTS, and column comparisons do not independently satisfy the write guard. JDBC drivers can include values in exception messages; avoid logging full exception chains in sensitive environments.

Observers receive placeholder SQL, timings, row counts and a failure flag, without bindings or exception messages. Raw SQL and DDL defaults may contain developer-authored literal values.

Do not file public issues containing exploit details, credentials, or customer data. Use the repository's private vulnerability reporting facility if enabled. A dedicated security contact and supported-version policy must be established before publication; this initial implementation is not yet a certified production release.
