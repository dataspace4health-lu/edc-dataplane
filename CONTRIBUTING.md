# Contributing Guide: edc-dataplane

## Overview

Thank you for contributing to `edc-dataplane`. This guide covers the development workflow, coding standards, testing requirements, and pull request process for this project.

---

## Repository Structure

```
edc-dataplane/
├── build.gradle.kts            # Root build — fat JAR, dependency pinning
├── settings.gradle.kts         # Multi-module project settings
├── gradle/libs.versions.toml   # Version catalog for all dependencies
├── Dockerfile                  # Two-stage build
├── config/checkstyle/          # Checkstyle configuration
├── extensions/
│   ├── http-pull/              # HTTP Pull proxy extension
│   │   └── src/
│   │       ├── main/java/com/nttdata/dataspace/dataplane/httppull/
│   │       └── test/java/com/nttdata/dataspace/dataplane/httppull/
│   ├── s3/                     # S3/MinIO download extension
│   │   └── src/
│   │       ├── main/java/com/nttdata/dataspace/dataplane/s3/
│   │       └── test/java/com/nttdata/dataspace/dataplane/s3/
│   └── common/                 # Reserved — no source yet
└── memory-bank/                # Axet Memory Bank (not part of the codebase)
```

---

## Prerequisites

- **Java 17** (JDK) — the Gradle wrapper will download the toolchain automatically.
- **Docker** — for building and testing container images.
- **Git** — configured with your `user.name` and `user.email`.

---

## Development Setup

```bash
# Clone the repository
git clone git@ssh.dev.azure.com:v3/Dataspace4Health/DS4H/edc-dataplane
cd edc-dataplane

# Build the fat JAR
./gradlew shadowJar

# Run all tests
./gradlew test

# Run checkstyle
./gradlew checkstyleMain checkstyleTest
```

---

## Coding Standards

### Java

- **Java 17** language features are permitted. The build targets `sourceCompatibility = 17`.
- Follow standard Java naming conventions:
  - Classes: `UpperCamelCase`
  - Methods/variables: `lowerCamelCase`
  - Constants: `UPPER_SNAKE_CASE`
- **No Spring Framework** — use EDC's own DI (`@Inject`, `@Provider`, `@Configuration`, `@Settings`).
- Prefer `java.net.http.HttpClient` over Apache HTTP or OkHttp to avoid EDC dependency conflicts.

### Extension Pattern

All new extensions must follow the EDC `ServiceExtension` pattern:

1. Implement `org.eclipse.edc.spi.system.ServiceExtension`.
2. Register via Java SPI: add the fully qualified class name to `META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`.
3. Use `@Inject` for EDC-provided services.
4. Use `@Provider` to expose new services to the EDC context.
5. Use `@Settings` records and `@Setting` annotations for typed configuration.

```java
public class MyExtension implements ServiceExtension {

    @Inject
    private Vault vault;

    @Setting(key = "my.config.key", description = "...", defaultValue = "default")
    private String myConfig;

    @Override
    public String name() {
        return "My Extension";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        // setup
    }
}
```

### Constants

Each extension must have a dedicated `*Constants` class:

```java
public final class MyExtensionConstants {
    public static final String EXTENSION_NAME = "My Extension";
    // ...
    private MyExtensionConstants() {}
}
```

### Security

- **Path sanitization**: Never use regex for path validation — implement character-by-character checks to avoid ReDoS.
- **SSRF prevention**: Always validate constructed URLs against their expected base.
- **Credential handling**: Never log credential values. You may log header names and vault key names.
- **Dependency CVEs**: When upgrading or adding dependencies, check for known CVEs and add version pins to the `resolutionStrategy` block in `build.gradle.kts` if needed.

---

## Adding a New Extension

1. Create the extension directory under `extensions/`:
   ```
   extensions/my-extension/
   ├── build.gradle.kts
   └── src/
       ├── main/java/com/nttdata/dataspace/dataplane/myextension/
       │   ├── MyExtension.java
       │   ├── MyExtensionConstants.java
       │   └── ...
       └── test/java/com/nttdata/dataspace/dataplane/myextension/
           └── MyExtensionTest.java
   ```

2. Add `META-INF/services/org.eclipse.edc.spi.system.ServiceExtension` under `src/main/resources/` with the fully qualified class name.

3. Register the subproject in `settings.gradle.kts`:
   ```kotlin
   include("extensions:my-extension")
   ```

4. Add a project dependency in the root `build.gradle.kts`:
   ```kotlin
   implementation(project(":extensions:my-extension"))
   ```

---

## Testing Requirements

### Unit Tests

- Every production class must have a corresponding unit test: `<ClassName>Test.java` in the mirrored test package.
- Use **JUnit 5** (`@Test`, `@BeforeEach`, `@ExtendWith(MockitoExtension.class)`).
- Use **Mockito** for mocking dependencies.
- Use **AssertJ** for fluent assertions (`assertThat(...).isEqualTo(...)`).
- Tests must be hermetic — no external network calls, no file system writes.

### Integration Tests

- Use **OkHttp MockWebServer** for HTTP backend simulation.
- Use **Testcontainers** with the MinIO image for S3 integration tests.
- Integration tests may be placed in a separate source set or marked with a JUnit tag.

### Running Tests

```bash
# All tests
./gradlew test

# Specific subproject
./gradlew :extensions:http-pull:test
./gradlew :extensions:s3:test

# With coverage
./gradlew test jacocoTestReport

# Aggregated report
./gradlew allTests
```

---

## Checkstyle

Checkstyle is enforced via the configuration in `config/checkstyle/checkstyle.xml`.

```bash
# Check main sources
./gradlew checkstyleMain

# Check test sources
./gradlew checkstyleTest
```

HTML reports are written to `build/reports/checkstyle/lint.html`.

Fix all checkstyle violations before submitting a PR. CI will fail on violations.

---

## Pull Request Process

1. **Branch naming**: use the format `task-<TICKET>` or `task-<TICKET>-<short-description>` (e.g. `task-1130-s3-relocation`).
2. **Keep PRs focused**: one logical change per PR. Avoid mixing refactors with feature work.
3. **Tests required**: new features and bug fixes must include tests. PRs without tests will not be merged.
4. **Checkstyle clean**: run `./gradlew checkstyleMain checkstyleTest` before opening the PR.
5. **Commit messages**: use clear, present-tense messages describing the change (e.g. `Relocate S3ObjectDownloadService to extensions/s3`).
6. **PR description**: briefly describe what changed, why, and how to test it.
7. **Security review**: if your change touches auth, path handling, credential management, or dependency versions, explicitly request a security review.

---

## Dependency Management

All dependency versions are centralized in `gradle/libs.versions.toml`. To add a new dependency:

1. Add the version under `[versions]` if not already present.
2. Add the library under `[libraries]`.
3. Reference it in the module's `build.gradle.kts` as `libs.<alias>`.

**Do not hardcode version strings** in individual `build.gradle.kts` files.

If a dependency has a known CVE, add a resolution strategy override in the `allprojects` block of the root `build.gradle.kts`:

```kotlin
resolutionStrategy.eachDependency {
    if (requested.group == "com.example" && requested.name == "vulnerable-lib") {
        useVersion("2.0.1")
        because("CVE-XXXX-YYYY: description")
    }
}
```

---

## Memory Bank

The `memory-bank/` directory contains Axet Memory Bank files that document project context. These are **not part of the application codebase** and should not be modified during regular feature development. Update them only when:

- A significant architectural change is made.
- A new pattern or convention is established.
- Explicitly requested (`update memory bank`).
