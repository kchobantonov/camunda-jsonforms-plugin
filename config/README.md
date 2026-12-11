# Java, Maven and frontend quality rules

[Project overview](../README.md) · [Server API](../plugin/README.md) · [Coverage reports](../coverage/README.md)

The repository has two formatting owners: Vite+ for the frontend and Spotless for
Java/Maven. Maven `verify` enforces both toolchains alongside tests and reporting.
Run Maven with Java 17, matching the CI and server target.

## Java and Maven formatting

From the repository root:

```sh
mvn spotless:apply
mvn spotless:check checkstyle:check
```

Spotless applies the pinned Google Java Format formatter in AOSP style (four-space
Java indentation). It removes unused imports, shortens unambiguous fully qualified
types, organizes imports, and rejects wildcard imports. Static imports form the
first group; each import group is alphabetically ordered. The rules cover main
and test Java sources plus the maintained Docker invoice bootstrap.

The same command formats every reactor `pom.xml` through SortPom: UTF-8, LF line
endings, two-space XML indentation and a consistent Maven element layout. Module
and plugin-execution order are preserved. Formatting does not change on each
build: `verify` checks, while `spotless:apply` is the explicit repair command.

## API documentation

[checkstyle.xml](checkstyle.xml) requires Javadoc on public types and public/protected
methods/constructors, and checks parameter/return tags on documented APIs. Simple
property accessors and methods annotated `@Override` or `@Bean` can rely on their
property/inherited/framework contract. Tests follow the import rules but do not
need Javadoc on individual test cases; that is the explicit scope of
[the test-documentation suppression](checkstyle-suppressions.xml).

Write comments explaining the operation's behavior, input scope, return value,
nullability and important failure conditions. The checks validate structure; API
review must still assess whether a comment accurately explains the contract.

Every Maven `verify` generates Javadoc with doclint enabled for malformed HTML,
invalid tags and broken references. Missing internal/field comments do not fail
doclint; missing public API comments are enforced separately by Checkstyle.
This also attaches the Javadoc JAR needed by Maven Central releases.

To regenerate only the server API documentation after the reactor has been built:

```sh
mvn -pl plugin -am javadoc:jar
```

The server API HTML is at `plugin/target/reports/apidocs/index.html`.

## Frontend checks

From `plugin-ui`:

```sh
pnpm format
pnpm lint
pnpm check-format
pnpm fallow:check
pnpm test:coverage
```

Vite+ owns TypeScript/Svelte formatting and linting; the existing ESLint pass covers
Svelte-specific rules, and fallow checks dead code and dependency/import structure.
The demo frontend shares the Vite+ settings and has its own fallow checks.
Frontend coverage uses a V8 provider pinned to the exact Vitest version bundled
by the pinned Vite+ release. Update those versions together.

## Complete verification

```sh
mvn clean verify
```

This checks Java/POM formatting, imports, public API documentation, frontend quality,
core/browser tests, Java tests, standalone workflow packaging and coverage reports.
Playwright's Linux system libraries must be installed before browser tests.
`-DskipBrowserTests=true` skips browser installation/tests and the browser consumer
check; Java/core tests and their coverage remain enabled. A clean build removes
old frontend coverage so a skipped suite does not leave a stale report.

CI uploads HTML/XML/LCOV coverage and API/checkstyle reports as downloadable
artifacts. See [report locations and interpretation](../coverage/README.md).
