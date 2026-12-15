# Build, CI and publication preparation

```sh
./gradlew build
./gradlew centralBundle
./gradlew publishToMavenLocal
```

The core build generates main/source/JavaDoc JARs and a Maven POM for `io.github.lemadane:jql:0.1.0`. `centralBundle` stages a Maven-layout ZIP locally; it performs no remote publication. Provide SIGNING_KEY/SIGNING_PASSWORD to produce signatures. Without them the bundle is unsigned and is not ready for Maven Central acceptance.

GitHub Packages publishing is configured with GITHUB_ACTOR/GITHUB_TOKEN. Maven Central submission uses the generated bundle and the owner's Central Publisher Portal account after namespace verification and release approval. No Central credentials are embedded, no automatic upload is configured, and no remote publication has been performed. JitPack configuration is included but has not been remotely verified.

CI uses disposable PostgreSQL 16/MySQL 8.4 services and tests JDK 21/25 against Spring Boot 3.5.14/4.0.0. Credentials in that workflow belong only to disposable test services. Release preparation uploads workflow artifacts without creating a release, pushing tags, or publishing packages.

Locally, real-server tests require JQL_POSTGRES_URL or JQL_MYSQL_URL pointing to disposable databases. They create randomly named tables and drop those tables afterwards. Without endpoints, those tests are explicitly skipped. Java 25 runtime verification uses `-PtestJavaVersion=25` while production compilation remains Java 21.

The 90% line-coverage gate applies to all core production code, with no class exclusions. Optional integration modules have their own tests but are not included in that percentage. Final API consistency review, complete cross-database validation and the remaining requirements in PROGRESS.md must be resolved before declaring a production release.
