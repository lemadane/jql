# Contributing

Use Java 21 and the checked-in Gradle wrapper. Run `./gradlew build` before submitting changes. Core runtime dependencies must remain empty. Keep SQL values parameterized and keep all JDBC resources inside their owning scope. Use four-space indentation and K&R braces.

Add behavior-focused tests for SQL binding order, failure cleanup, dialect changes and transaction semantics. Do not add coverage-only tests. The core check task enforces 90% line coverage. Real server tests use disposable databases identified by `JQL_POSTGRES_URL` and `JQL_MYSQL_URL`; missing endpoints produce explicit skipped tests.

Update API documentation, CHANGELOG.md, and PROGRESS.md alongside behavior changes. Review the complete acceptance contract in docs/REQUIREMENTS.txt and the remaining work in PROGRESS.md. Never commit database credentials, signing material, or build output.
