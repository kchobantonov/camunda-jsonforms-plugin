# Camunda Tomcat images with JSON Forms

These images assemble the Camunda Community Tomcat distribution directly, following
[Camunda's upstream Docker build](https://github.com/camunda/docker-camunda-bpm-platform/blob/8d108f2130178cbfdbbea802bf5087b38bd5c765/Dockerfile).
They install an Alpine/Java 17 runtime, JDBC drivers, JMX exporter and the upstream
startup scripts, then add JSON Forms engine services, REST handlers, Tasklist and
Cockpit integration and the separate invoice example. No prebuilt Camunda image is
required. They do not run the Spring Boot demo or its standalone workflow page.

| Dockerfile | Additions |
| --- | --- |
| `Dockerfile` | JSON Forms integration and updated invoice examples |
| `Dockerfile-history` | The same integration plus the pinned Cockpit/Tasklist history plugins |
| `Dockerfile-history-keycloak` | The history variant plus Keycloak identity-provider integration |

Camunda's familiar arguments remain: `VERSION=7.24.0`, `DISTRO=tomcat` and
`SNAPSHOT=false`. Release builds download the versioned archive from Camunda's
public download center and resolve dependency versions from
`camunda-database-settings` on Maven Central. The former Artifactory release
archive endpoint requires authentication, so it is not the default release source.
Only Jakarta-based Tomcat distributions are supported; Run/WildFly are unsupported.

Additional build arguments:

| Argument | Default / purpose |
| --- | --- |
| `ALPINE_VERSION` | `3.24`, used by both distribution builder and runtime |
| `CAMUNDA_DISTRO_URL` | Optional complete archive URL; overrides the default distribution download |
| `MYSQL_VERSION`, `POSTGRESQL_VERSION` | Otherwise read from Camunda's database-settings POM |
| `JMX_PROMETHEUS_VERSION` | `1.0.1`, matching the referenced upstream build |
| `MAVEN_PROXY_HOST`, `MAVEN_PROXY_PORT`, `MAVEN_PROXY_USER`, `MAVEN_PROXY_PASSWORD` | Optional upstream Maven proxy options |

`CAMUNDA_IMAGE` has been removed. Use Docker's `--platform` option for architecture
selection. The startup environment, ports, `tini` entrypoint and non-root
`camunda` user follow upstream. See
[upstream configuration](https://github.com/camunda/docker-camunda-bpm-platform/blob/8d108f2130178cbfdbbea802bf5087b38bd5c765/README.md)
for server/database settings.

`SNAPSHOT=true` requests Maven snapshot coordinates from Camunda Artifactory;
availability and authentication depend on that repository. To supply Maven
credentials or mirrors without copying settings into the image:

```sh
docker build --build-arg SNAPSHOT=true --build-arg VERSION=7.24.0 \
  --secret id=maven_settings,src=/path/to/settings.xml -t camunda-jsonforms:snapshot .
```

The server id for Camunda artifact resolution is `camunda-nexus`. No snapshot is
requested by the default release build. `CAMUNDA_DISTRO_URL` can also select an
available compatible archive; it does not change the dependency metadata version.

## Build and run

The UI installs the published JSON Forms Svelte `2.0.0` releases from the registry.
No local renderer archives or sibling checkout are required. `.dockerignore`
excludes host dependencies, generated outputs, old local integration caches and IDE files.

From the repository root:

```sh
docker build -t camunda-jsonforms:7.24.0 .
docker run --rm -p 8080:8080 camunda-jsonforms:7.24.0
```

Open `http://localhost:8080/camunda`. The invoice demo retains the shipped demo
users (normally `demo` / `demo`) when the identity service is writable. Start an
invoice from the Tasklist or the Cockpit JSON Forms tab. Both invoice versions are
deployed separately with their JSON resource bundles. Startup no longer creates
sample process instances through the old unvalidated seed-data helper.

The preparation and descriptor installer are JavaScript modules. Their pinned
XML/ZIP dependencies are installed in a Node build stage; no Python is needed.
Node used temporarily for installation is removed from the final runtime layer.

The build compiles only the plugin reactor, including the current Svelte UI. The
Spring Boot demo is not installed into the image. No local Java build is required
before `docker build`; all frontend dependencies are resolved from the lockfile.

```sh
docker build -f Dockerfile-history -t camunda-jsonforms-history:7.24.0 .
docker run --rm -p 8080:8080 camunda-jsonforms-history:7.24.0
```

The history source is pinned by `HISTORY_COMMIT`; it builds with Node 22 and `npm ci`.
A JavaScript one-shot driver awaits all Rollup writes/close hooks and then exits,
since the pinned upstream compiler plugins otherwise leave watch handles open.
The Tasklist configuration loads the current JSON Forms component loader.

## Standalone configuration

This is a shared Tomcat engine, so Spring Boot's `application.yaml` is not read.
Configure JSON Forms with these container environment variables:

| Variable | Default |
| --- | --- |
| `JSONFORMS_REQUIRE_SCHEMA` | `true` |
| `JSONFORMS_VALIDATE_ON_START` | `true` |
| `JSONFORMS_VALIDATE_ON_COMPLETE` | `true` |
| `JSONFORMS_VALIDATE_ON_TASK_ACTIONS` | `true` |
| `JSONFORMS_SUBMISSION_AUDIT_ENABLED` | `false` |
| `JSONFORMS_SUBMISSION_AUDIT_VARIABLE_NAME` | `__jsonformsSubmission` |
| `JSONFORMS_SUBMISSION_AUDIT_EXCLUDED_VARIABLES` | Empty; comma-separated names |

Auditing uses [native task-local values and JSON metadata](submission-audit.md).
Enabling it also enables direct task validation. The invoice BPMN declares the
validator explicitly and uses deployed resources, so rendering, filtering and
validation select the same schema. Tasks without validators retain native behavior.
Cockpit defaults to light mode; renderer overrides can be supplied through the
existing `window.camundaJsonFormsCockpit` host configuration.

The overlay registers `JsonFormsStandalonePlugin` in the existing `bpm-platform.xml`
and retains the base engine plugins and datasource. It sets automatic task grants
to `TASK_WORK` when that property is not explicitly configured. Engine libraries
live in Tomcat's shared classloader; REST and Cockpit adapters are installed in the
corresponding web apps. REST validation errors and request locales work on both
`/engine-rest` and the authenticated webapp `/camunda/api/engine` surface.

Authentication follows the upstream distribution's native policy. Its external
REST API can be unauthenticated by default; enable its native
authentication and authorization before exposing it to untrusted callers. These
images do not include the Spring demo's synthetic guest identity or its REST
allowlist. Schema guards cover declared form submissions, not arbitrary raw
variable-write APIs; see [task action validation](task-action-validation.md).

For an external database, use the upstream `DB_DRIVER`, `DB_URL`,
`DB_USERNAME`, `DB_PASSWORD` and `WAIT_FOR` environment variables, or its supported
secret-file settings. The existing Compose file starts the local dependency
services; it does not automatically start one of these images.

## Keycloak variant

```sh
docker build -f Dockerfile-history-keycloak -t camunda-jsonforms-keycloak:7.24.0 .
docker run --rm -p 8080:8080 --env-file /path/to/keycloak.env camunda-jsonforms-keycloak:7.24.0
```

Supply these values at runtime:

```dotenv
KEYCLOAK_ISSUER_URL=https://identity.example.test/realms/example
KEYCLOAK_ADMIN_URL=https://identity.example.test/admin/realms/example
KEYCLOAK_CLIENT_ID=camunda-identity-service
KEYCLOAK_CLIENT_SECRET=replace-at-runtime
KEYCLOAK_ADMINISTRATOR_GROUP_NAME=camunda-admin
```

Issuer URL, admin URL, client id and client secret are required. The administrator
group defaults to `camunda-admin`. The image uses Keycloak plugin `7.24.0`,
configurable through `CAMUNDA_KEYCLOAK_VERSION`, and does not bake a client secret
or a private network address into the image. It retains certificate validation.
The invoice app skips demo-user creation for this read-only identity provider.
Configure realm users/groups and authorizations on your Keycloak server.
This is identity-provider integration, not an SSO/OIDC login-flow implementation;
see the [Keycloak plugin documentation](https://github.com/camunda-community-hub/camunda-platform-7-keycloak).

## Verification

The Maven `docker` profile creates the standalone dependency set. The installer
adapts the native distribution descriptors rather than replacing them wholesale.
Local integration verification applies the same generated overlay to Camunda's
matching Tomcat distribution, independently of access to an image registry. With
an image running locally, run:

```sh
node docker-camunda-bpm-platform/tests/smoke.mjs http://localhost:8080
```

The check covers login, light-mode Cockpit assets, deployed forms, invalid start and
task actions, valid file submission/completion, and cleanup of its own test instance.
Set `CAMUNDA_TEST_USER` and `CAMUNDA_TEST_PASSWORD` when using different credentials.
For the isolated JavaScript tooling tests:

```sh
npm --prefix docker-camunda-bpm-platform ci
npm --prefix docker-camunda-bpm-platform test
```

Add `--audit` to the smoke command when the image was started with
`JSONFORMS_SUBMISSION_AUDIT_ENABLED=true`; it also checks stored metadata and
native historic task-local values.

Full image builds require Alpine, Maven and Node base images, the Camunda
distribution archive, Maven/npm dependencies and the pinned optional history-plugin
repository.
The Keycloak login flow additionally requires a configured reachable Keycloak
server; a successful runtime build alone does not verify that integration.

Tasklist JSON Forms defaults can be overridden with `JSONFORMS_TASKLIST_CONFIG`,
a JSON object merged over the embedded form defaults. This is separate from
Cockpit configuration and exposes only explicitly supplied frontend settings.
