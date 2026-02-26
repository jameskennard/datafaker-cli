# CLAUDE.md — datafaker-explorer

This file provides context for AI assistants working on this project.

---

## Project overview

`datafaker-explorer` is a CLI tool that uses reflection to discover and invoke every
data-generating method on a [datafaker](https://github.com/datafaker-net/datafaker)
provider, printing the results to stdout. It is intended as a developer utility for
quickly seeing what a provider produces.

---

## Build & run

```bash
# Build fat jar
mvn package

# Run
java -jar target/datafaker-explorer-1.0.0.jar <Provider> [<Provider> ...]

# Examples
java -jar target/datafaker-explorer-1.0.0.jar Aws
java -jar target/datafaker-explorer-1.0.0.jar Aws Barcode Address
```

---

## Key technology decisions

| Decision | Choice | Reason |
|---|---|---|
| Java version | 25 | User requirement |
| Packaging | Fat jar via `maven-shade-plugin` | Single portable artefact, no classpath hassle |
| Provider discovery | Reflection over `Faker.class.getMethods()` | No hardcoded provider list; automatically picks up new providers added in future datafaker releases |
| Method filtering | Return type must be in `SIMPLE_TYPES` | Avoids calling methods that return nested providers or other complex objects |
| Infrastructure exclusion | Exclude methods declared on `AbstractProvider` or `Object` | Prevents calling `faker()`, `resolve()`, `hashCode()`, etc. |

---

## Source layout

```
src/main/java/com/example/datafaker/
└── Main.java          — single class, all logic lives here
```

The project is intentionally kept as a single source file for simplicity. If it grows
significantly, consider splitting into:

- `ProviderResolver.java` — finding and instantiating providers from `Faker`
- `MethodExplorer.java` — reflecting over a provider and invoking its methods
- `OutputFormatter.java` — formatting and printing results

---

## Output format

```
Provider.method = value                         # successful call
# Provider.method => SKIPPED (requires arguments)   # method has parameters
# WARN Provider.method => <message>             # method threw an exception
# ERROR 'Name' => no provider found...          # unknown provider name
```

Lines starting with `#` are informational/diagnostic. This makes the output trivially
filterable with `grep -v '^#'` if only the data values are needed.

---

## Known limitations & future enhancement ideas

### Output & formatting
- **Machine-readable output** — add `--format json` or `--format csv` flags so the
  output can be consumed programmatically.
- **Filtering methods** — add `--method <pattern>` to only print methods whose name
  matches a glob or regex (e.g. `--method '*region*'`).
- **Repeat mode** — add `--repeat N` to call each method N times and print N values,
  useful for inspecting the distribution of generated data.

### Provider discovery
- **List all providers** — add a `--list` flag that prints every available provider
  name (i.e. every no-arg method on `Faker` that returns a provider type) so users
  don't need to consult the datafaker docs.
- **Fuzzy matching** — if a provider name is not found, suggest close matches using
  edit distance (e.g. "Did you mean 'Aws'?").
- **Glob/wildcard provider names** — allow `*` to run all providers at once.

### Methods with arguments
- Currently methods that require arguments are skipped with a note. A future
  enhancement could attempt to call them with sensible type-based defaults:
  - `int` / `long` → `0`
  - `String` → `""`
  - `boolean` → `false`
  - `Locale` → `Locale.ENGLISH`
  This logic should live in a dedicated `ArgumentSynthesiser` class.

### Locale support
- `Faker` accepts a `Locale` constructor argument. Add a `--locale <tag>` flag
  (e.g. `--locale de`, `--locale zh-CN`) so locale-sensitive providers produce
  localised output.

### Testing
- There are currently no automated tests. Good first tests to add:
  - Unit test that `isInfrastructureMethod` correctly excludes `Object`/`AbstractProvider` methods.
  - Unit test that `isProviderType` accepts valid provider return types and rejects primitives/strings.
  - Integration test that runs `Main.main(new String[]{"Aws"})` and asserts the output
    contains at least one `Aws.` line and no `# ERROR` lines.
- Use JUnit 5 (`junit-jupiter`) and `SystemLambda` (or JUnit 5's `@CaptureOutput`) to
  capture stdout in tests.

### UX
- **Colour output** — use ANSI codes (or [jansi](https://github.com/fusesource/jansi))
  to colour-code successful values, skipped methods, and warnings.
- **Progress indicator** — when running many providers, print a summary line at the
  end: `X values generated, Y skipped, Z warnings`.
- **Exit codes** — currently always exits 0 (or 1 for no args). Consider exiting non-zero
  if any `# ERROR` or `# WARN` lines were emitted, useful in CI.

---

## Dependencies

| Artifact | Version | Purpose |
|---|---|---|
| `net.datafaker:datafaker` | `2.5.4` | The fake data library being explored |

When upgrading datafaker, check the [changelog](https://github.com/datafaker-net/datafaker/releases)
for any renamed or removed providers that might affect the reflection-based discovery.

---

## Reflection approach — things to watch out for

- **Bridge methods** — the JVM sometimes generates synthetic bridge methods for
  covariant return types. These are excluded by `Modifier.isPublic` + the fact that
  bridge methods typically have the same name as a real method and will be deduplicated
  by the `skippedArgsAlreadyNoted` set if they have parameters.
- **Provider subclasses** — some providers inherit methods from a base class. This is
  fine; `getMethods()` returns all public methods including inherited ones.
- **Providers returning other providers** — some methods on a provider return a nested
  provider rather than a value (e.g. `Address.city()` is a `String`, but hypothetically
  a method could return a `Country` provider). These are silently filtered out by the
  `SIMPLE_TYPES` check on the return type.
