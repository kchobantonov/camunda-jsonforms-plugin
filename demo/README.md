# Camunda JSON Forms demo application

A runnable Spring Boot host for the [server Maven plugin](../plugin/README.md),
Tasklist/Cockpit integration, and the [standalone workflow component](../plugin-ui/packages/camunda-jsonforms-workflow/README.md).
This application is a development/demo module and is not published to Maven Central.

[Project overview](../README.md) · [Demo frontend](frontend/README.md) · [Docker runtime](../docs/docker.md)

## Run locally

Use Java 17 and Maven. From the repository root, start the database configured by
`application.yaml`:

```sh
docker compose up -d mysql
```

The supplied database settings are `jdbc:mysql://localhost:3306/demo`, username
`demo`, password `demo`. Wait for MySQL to accept connections, then build/install
the reactor and launch the application:

```sh
mvn -B -DskipBrowserTests=true clean install
mvn -pl demo spring-boot:run
```

The build installs Node/pnpm, builds the UI and demo host, and copies the complete
workflow distribution into the demo's static resources. Use `mvn clean verify`
for the full check including browser tests; Linux hosts also need Playwright's
system libraries. See [frontend setup](../plugin-ui/README.md).

| Page | Purpose |
| --- | --- |
| `http://localhost:8080/workflow/` | Select one of four public/secured workflows and adjust its appearance |
| `http://localhost:8080/camunda/app/tasklist/` | Start processes and work on tasks with the embedded form component |
| `http://localhost:8080/camunda/app/cockpit/` | Inspect process definitions/instances with the JSON Forms tabs |

The demo administrator is `demo` / `demo`. The public workflow choices support
anonymous access; secured choices use the demo session login. These are demo
credentials and permissions; applications using the Maven plugin supply their own
authentication and authorization setup.

Override datasource/server settings through normal Spring Boot configuration when
using another local database or port. The separate Tomcat Docker images do not
include this Spring Boot application or its `/workflow/` demonstration page.

## How the demo is assembled

- [Application.java](src/main/java/io/github/kchobantonov/camunda/jsonforms/demo/Application.java)
  enables the server integration with `@EnableJsonForms`.
- [application.yaml](src/main/resources/application.yaml) configures validation,
  renderer defaults, task auditing, history and database access.
- [Process resources](src/main/resources/processes) contain BPMN models and their forms.
- [Workflow page](src/main/resources/static/workflow/index.html) and its stylesheet
  are the authored page assets.
- [Frontend host](frontend/src/main.ts) calls the workflow package's `define` entry
  once to register the workflow and appearance elements with shared URL/session
  defaults. Each instance supplies its selected process key and start mode.

The demo adds its own session controller, CSRF handling and anonymous-workflow
allowlist. Those application-specific endpoints are not APIs supplied by the server
plugin or the npm component.

## Verify the running application

With the demo running, use:

```sh
pnpm --dir demo/frontend test:workflow
pnpm --dir demo/frontend test:integration
```

These are live integration checks; Maven's in-memory/HTTP tests do not require a
separately running demo. Set `CAMUNDA_DEMO_URL`, `CAMUNDA_DEMO_USER` and
`CAMUNDA_DEMO_PASSWORD` to target a different local demo configuration. Browser
screenshots are written under `demo/target/browser-smoke`.

See [frontend development and integration checks](frontend/README.md),
[task-action validation](../docs/task-action-validation.md), and
[submission auditing](../docs/submission-audit.md) for additional details.

Maven verification also produces a demo JaCoCo report and contributes execution data
to the [backend aggregate](../coverage/README.md). Java/POM formatting and public API
checks follow the shared [quality rules](../config/README.md).
