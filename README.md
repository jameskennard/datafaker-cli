# datafaker-explorer

A command-line tool that takes one or more [datafaker](https://github.com/datafaker-net/datafaker)
provider names and prints every available random value those providers can generate.

## Requirements

- Java 25+
- Maven 3.8+

## Build

```bash
mvn package
```

This produces a self-contained fat jar at `target/datafaker-explorer-1.0.0.jar`.

## Usage

```bash
java -jar target/datafaker-explorer-1.0.0.jar <Provider> [<Provider> ...]
```

Provider names are **case-insensitive** and match the method names on `net.datafaker.Faker`
(e.g. `Aws`, `aws`, or `AWS` all work).

### Examples

```bash
# Single provider
java -jar target/datafaker-explorer-1.0.0.jar Aws

# Multiple providers
java -jar target/datafaker-explorer-1.0.0.jar Aws Barcode Address
```

### Sample output

```
Aws.accountId = 123456789012
Aws.region = eu-west-1
Aws.service = s3
# Aws.someMethod(String) => SKIPPED (requires arguments)
Barcode.ean13 = 1234567890128
Barcode.ean8 = 12345670
Barcode.gtin13 = 1234567890128
Barcode.gtin8 = 12345670
Barcode.type = EAN-13
```

### Output format

| Line prefix | Meaning |
|---|---|
| `Provider.method = value` | Successful call |
| `# Provider.method => SKIPPED (requires arguments)` | Method needs parameters — skipped |
| `# WARN Provider.method => <message>` | Method threw an exception |
| `# ERROR 'Name' => no provider found…` | No matching provider found on `Faker` |

## How it works

At runtime the tool uses reflection to:

1. Scan all public no-arg methods on `net.datafaker.Faker` whose return type is a
   datafaker provider class.
2. Match them case-insensitively against the supplied CLI arguments.
3. For each matched provider, scan all its public methods:
   - **No-arg, simple return type** → invoke and print the result.
   - **Requires arguments** → print a skip notice (once per method name).
   - **Returns a complex type** → silently ignored (these are nested providers or
     infrastructure methods, not data-generating methods).
4. Methods inherited from `AbstractProvider` (e.g. `faker()`) and `Object` are
   always filtered out.

## Full list of providers

See the [datafaker documentation](https://www.datafaker.net/documentation/providers/)
for the complete list of available providers.
