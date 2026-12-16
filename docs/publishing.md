# Publishing Jql

The release coordinates are `io.github.lemadane:jql:0.1.0` and
`io.github.lemadane:jql-spring:0.1.0`. The optional MCP application is distributed
as ZIP/TAR release assets. Publication requires explicit maintainer authorization.

## Validation

```sh
./gradlew build :jql-mcp:installDist
python3 scripts/evaluate-ai.py
python3 scripts/test-ai-tools.py
```

The core coverage gate is 90%. Real database tests use disposable endpoints identified
by JQL_POSTGRES_URL, JQL_MYSQL_URL and JQL_ORACLE_URL. Absent endpoints are skipped.
The Verify workflow tests Java 21/25 and Spring Boot 3.5.14/4.0.0 with PostgreSQL/MySQL.

## GitHub Packages and release downloads

The `Publish release` workflow runs for `v*` tags or an explicit workflow dispatch
with an existing tag. It verifies that the tag matches the Maven version, runs the
build and evaluations, then publishes both libraries with the repository's ephemeral
GITHUB_TOKEN and `packages: write` permission. It downloads the POM/main/source/JavaDoc
artifacts and compares SHA-256 hashes against the build before creating a release and
attaching MCP distributions. GitHub Maven downloads require package-reading credentials.

Manual publication tasks (credentials supplied through GITHUB_ACTOR/GITHUB_TOKEN):

```sh
./gradlew :publishMavenJavaPublicationToGitHubPackagesRepository :jql-spring:publishMavenJavaPublicationToGitHubPackagesRepository
python3 scripts/verify-github-packages.py
```

## Maven Central

Use either SIGNING_KEY/SIGNING_PASSWORD environment variables or `-PsignWithGpg`
with a local GPG key configured through `signing.gnupg.keyName` in the user's Gradle
properties. Unlock the key in a local terminal first if GPG requires a passphrase.
Never put signing secrets in the repository or command-line arguments.

```sh
./gradlew centralBundle -PsignWithGpg
python3 scripts/publish-central.py validate
python3 scripts/publish-central.py upload
python3 scripts/publish-central.py status
# Once the reported deploymentState is VALIDATED:
python3 scripts/publish-central.py publish
python3 scripts/publish-central.py status
```

The script uses CENTRAL_USERNAME/CENTRAL_PASSWORD or the existing
mavenCentralUsername/mavenCentralPassword in ~/.gradle/gradle.properties. It verifies
bundle checksums and GPG signatures before upload, records the deployment ID under
ignored build output, and refuses to publish unless Central reports VALIDATED.
An unsigned `centralBundle` is useful for inspection but is not publishable to Central.
Clear only generated staging output before preparing a new signed bundle so stale
artifacts cannot be included. Central releases are immutable; do not overwrite a
published version. The namespace must belong to the publishing account.

## JitPack

`jitpack.yml` builds the tagged commit with Java 21 and `publishToMavenLocal`.
Request the tag through JitPack and inspect its build status and build.log before
claiming availability. With the repository's two published modules, individual
coordinates are `com.github.lemadane.jql:jql:<tag>` and
`com.github.lemadane.jql:jql-spring:<tag>`, resolved from `https://jitpack.io`.
Verify the generated POMs, JARs and Spring dependency mapping after the build.

## Release status

See ENGINEERING_REPORT.md for dated publication evidence. A configured repository,
local staging ZIP or successful build alone does not establish registry publication.
