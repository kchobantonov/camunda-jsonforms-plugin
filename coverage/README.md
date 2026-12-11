# Coverage reports

This private Maven module combines backend execution data from the plugin and demo.
It is a reporting helper, excluded from Maven Central publication. It has no Java
runtime code and is not needed by applications using the plugin.

[Quality commands](../config/README.md) · [Server plugin](../plugin/README.md) · [Frontend workspace](../plugin-ui/README.md)

## Generate reports

From the repository root:

```sh
mvn clean verify
```

Maven runs JaCoCo for the backend and the Vitest V8 coverage provider for the
frontend. Reports are generated without a separate server/database deployment.
The existing live demo browser smoke checks remain separate integration commands.

| Report | HTML entry | Machine-readable output |
| --- | --- | --- |
| Backend aggregate | `coverage/target/site/jacoco-aggregate/index.html` | `jacoco.xml` and `jacoco.csv` beside the HTML |
| Server plugin unit coverage | `plugin/target/site/jacoco/index.html` | `jacoco.xml` and `jacoco.csv` |
| Demo backend coverage | `demo/target/site/jacoco/index.html` | `jacoco.xml` and `jacoco.csv` |
| TypeScript core | `plugin-ui/packages/camunda/coverage/index.html` | `lcov.info` and `coverage-summary.json` |
| Svelte UI and component entries | `plugin-ui/packages/camunda-jsonforms-ui/coverage/index.html` | `lcov.info` and `coverage-summary.json` |

The aggregate report combines both backend modules' execution data, so calls into
the plugin from demo integration tests contribute to the plugin's aggregate
coverage. Per-module reports show coverage from that module's own test execution.
The JaCoCo agent instruments project-owned `io.github.kchobantonov` classes rather
than the Camunda/Spring dependency implementations.

Frontend reports include authored core/UI code and the public/private component
entry points. Vendored shadcn primitives and locale data are excluded from the UI
report so its figures describe maintained application logic. The core report
includes its untested source files; it is not limited to imported files that ran.
The demo host's live page is exercised by its existing integration checks and is
not included in the frontend unit/browser coverage figures.

There is no percentage gate yet. These reports establish a baseline; they do not
claim that covered lines prove correct behavior. Future thresholds should be based
on the measured scope and meaningful tests rather than excluding untested code.

## Frontend-only coverage

From `plugin-ui`:

```sh
pnpm test:coverage
pnpm --filter @chobantonov/camunda-jsonforms test:coverage
pnpm --filter camunda-jsonforms-ui test:coverage
```

The ordinary `pnpm test` command still runs without coverage. In Maven, coverage is
enabled for the normal `verify` test executions. `-DskipBrowserTests=true` omits the
UI/browser reports while retaining core and backend coverage.

## GitHub artifacts

CI uploads `coverage-and-api-reports`; release verification uploads
`release-coverage-and-api-reports`. These contain the available backend/frontend
reports, server Javadoc HTML and Checkstyle XML. Reports are collected even when a
later check fails; inspect which suites completed before interpreting a partial run.

Java/POM source checks can be run quickly with
`mvn spotless:check checkstyle:check`; full report generation belongs to `verify`.
