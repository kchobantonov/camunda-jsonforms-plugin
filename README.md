# [Camunda](https://camunda.com/) [JSON Forms](https://jsonforms.io/) Plugin

Provides client-side and server-side integration for using Camunda Embedded Forms with JSON Forms using the current [Svelte JSON Forms shadcn renderers](https://github.com/kchobantonov/jsonforms-svelte).

The UI migration provides a single-form element for Tasklist/Cockpit and a
workflow element for standalone pages. See [UI development and packaging](plugin-ui/README.md)
and the [migration specification](docs/form-validation-and-webcomponents-spec.md).
The Java demo includes `/workflow/`, with four public/secured workflows and live appearance settings.

## Cockpit demo

Start a process from its JSON Forms tab, complete parallel user tasks, and confirm
the outcome directly in Camunda Cockpit.

[![JSON Forms in Camunda Cockpit: start a process and complete its user tasks](docs/media/jsonforms-cockpit-demo.gif)](docs/media/jsonforms-cockpit-demo.webm)

[Watch the full video (37 seconds)](docs/media/jsonforms-cockpit-demo.webm) ·
[Run the demo locally](demo/README.md)

## Tasklist demo

Start a process with its JSON Forms start form, claim the parallel user tasks,
and complete the final confirmation directly in Camunda Tasklist.

[![JSON Forms in Camunda Tasklist: start a process, claim tasks and complete their forms](docs/media/jsonforms-tasklist-demo.gif)](docs/media/jsonforms-tasklist-demo.webm)

[Watch the full video (36 seconds)](docs/media/jsonforms-tasklist-demo.webm) ·
[Run the demo locally](demo/README.md)

## Documentation and subprojects

Start with the server guide when adding JSON Forms to a Camunda application, or
with the workflow guide when embedding a process UI in a separate website.
The npm workflow component connects to a server with the Maven integration installed.

| Subproject / guide | What it covers |
| --- | --- |
| [Server Maven plugin](plugin/README.md) | Maven installation, `@EnableJsonForms`, form deployment, validation and host configuration |
| [Workflow web component](plugin-ui/packages/camunda-jsonforms-workflow/README.md) | npm installation, custom tags/defaults, process hosting, appearance panel and authentication integration |
| [Runnable Java demo](demo/README.md) | Local database, startup, example processes, credentials and live integration checks |
| [Frontend workspace](plugin-ui/README.md) | Node/pnpm setup, package layout, builds, quality checks and packaging |
| [TypeScript core](plugin-ui/packages/camunda/README.md) | Private transport, variable mapping and workflow logic shared by the UI components |
| [Shared Svelte UI](plugin-ui/packages/camunda-jsonforms-ui/README.md) | Private implementation, component properties/events, renderer settings and maintenance |
| [Tasklist/Cockpit form component](plugin-ui/packages/camunda-jsonforms-form/README.md) | Private form component bundled in the server JAR |
| [Demo frontend](demo/frontend/README.md) | Application-owned workflow registration, session handling and browser smoke checks |
| [Release procedure](docs/releasing.md) | Maven Central, npm and Docker setup, publication and recovery |
| [Quality rules](config/README.md) | Java/POM formatting, explicit imports, API Javadoc, Vite+ and CI checks |
| [Coverage reports](coverage/README.md) | Backend aggregation and frontend HTML/XML/LCOV report locations |
| [Docker assembly](docker-camunda-bpm-platform/README.md) | Runtime build scripts and image maintenance; see [image usage](docs/docker.md) for running/configuring containers |

The version examples describe the intended release coordinates. Until those
versions are published, use the local Maven installation and workflow tarball
instructions in the respective guides.

For form authors, see [form resources](docs/form-resources.md), the
[variable mapping reference](#form-variables), [server validation](#server-side-schema-validation),
[task action validation](docs/task-action-validation.md), and
[submission auditing](docs/submission-audit.md).
For maintainers, see [release setup](#releases) and
[shadcn component maintenance](plugin-ui/packages/camunda-jsonforms-ui/SHADCN.md).

## Form variables

The form's `*.schema.json` has `type: object`: its root properties are the process variables.
For example, `properties.firstName: { "type": "string" }` defines a String variable named
`firstName`; the form itself is not a `type: string` schema. Nested properties remain inside
their parent variable. The client derives the default type:

| JSON Schema type               | Camunda variable type |
| ------------------------------ | --------------------- |
| `string`                       | `String`              |
| `integer`                      | `Integer`             |
| `number`                       | `Double`              |
| `boolean`                      | `Boolean`             |
| `object` or `array`            | `Json` (Spin JSON)    |
| `string` with `format: binary` | `File`                |
| `null`                         | `Null`                |

A nullable scalar such as `"type": ["string", "null"]` still maps to `String`.
Multiple non-null types map to `Json`. Absent, undefined and `readOnly` form properties
are skipped on submission; a supplied null is sent as null with its resolved variable type.

### Choose JSON or ArrayList for an array

Arrays use Spin JSON by default. To store a Java collection, add
`"x-camunda": { "type": "Object" }` to the root property:

```json
{
  "type": "object",
  "properties": {
    "jsonTags": {
      "type": "array",
      "items": { "type": "string" }
    },
    "listTags": {
      "type": "array",
      "items": { "type": "string" },
      "x-camunda": { "type": "Object" }
    }
  }
}
```

Given `["rush"]` for both fields, the client sends these REST variables automatically:

```json
{
  "variables": {
    "jsonTags": {
      "type": "Json",
      "value": "[\"rush\"]",
      "valueInfo": {}
    },
    "listTags": {
      "type": "Object",
      "value": "[\"rush\"]",
      "valueInfo": {
        "objectTypeName": "java.util.ArrayList<java.lang.String>",
        "serializationDataFormat": "application/json"
      }
    }
  }
}
```

Both values travel as JSON text. `jsonTags` becomes a Spin JSON node, while `listTags`
becomes an `ArrayList<String>` when the engine deserializes it. A process expression can
use `${listTags.contains('rush')}` or `${listTags.size()}`; Spin JSON uses APIs such as
`${jsonTags.elements()}`. `ArrayList` is an `objectTypeName`, not a REST variable `type`.
Use `"x-camunda": { "type": "Json" }` to select Spin JSON explicitly.

The engine must have the Spin process engine plugin and its Jackson JSON data format installed.
Changing a deployed variable from Spin JSON to a Java collection also changes the API its
process expressions consume, so coordinate the form change with the process version.

### Derived and explicit Java types

With `x-camunda.type: Object`, the client derives the following names:

| Property schema                                                 | Derived `objectTypeName`                              |
| --------------------------------------------------------------- | ----------------------------------------------------- |
| Array of strings                                                | `java.util.ArrayList<java.lang.String>`               |
| Array of integers                                               | `java.util.ArrayList<java.lang.Integer>`              |
| Array of numbers                                                | `java.util.ArrayList<java.lang.Double>`               |
| Array of booleans                                               | `java.util.ArrayList<java.lang.Boolean>`              |
| Any of those arrays with `uniqueItems: true`                    | `java.util.LinkedHashSet<item type>`                  |
| Object without `properties`, with scalar `additionalProperties` | `java.util.LinkedHashMap<java.lang.String,item type>` |

Supply `valueInfo.objectTypeName` to override the derived name. For example, this keeps an
ArrayList even though the schema requires unique items:

```json
{
  "type": "array",
  "uniqueItems": true,
  "items": { "type": "string" },
  "x-camunda": {
    "type": "Object",
    "valueInfo": {
      "objectTypeName": "java.util.ArrayList<java.lang.String>"
    }
  }
}
```

Arrays of objects, tuples, unresolved item references, mixed item types and fixed-property
objects need an explicit name when stored as `Object`. For example,
`java.util.ArrayList<com.example.Order>` requires that class on the engine's classpath.
The form fails to load if an Object mapping has neither a derivable nor an explicit name.
Java array names use JVM descriptor syntax such as `[Ljava.lang.String;`, not `String[]`.
The browser cannot verify whether an explicitly named class exists or can be deserialized.

Object variables always use `application/json` serialization; another format is rejected.
`x-camunda.valueInfo` also supports metadata such as `"transient": true`, without requiring
a type override:

```json
{
  "type": "string",
  "x-camunda": { "valueInfo": { "transient": true } }
}
```

### Button variables

A UI schema `Button` can submit variables alongside the form data:

```json
{
  "type": "Button",
  "action": "camunda:complete",
  "text": "Approve",
  "variables": {
    "decision": { "type": "String", "value": "approved" },
    "listTags": { "value": ["rush"] }
  }
}
```

Using the schema above, `listTags` inherits its Object descriptor and is serialized as an
ArrayList. Explicit button `type` and `valueInfo` override the property's descriptor, and
button values take precedence over form values with the same name. Arrays and objects are
serialized automatically; existing serialized Json/Object strings and base64 File values
are preserved for compatibility. An undeclared button variable without a type is left for
the engine to infer.

This mapping applies to `camunda:submit`, `camunda:complete`, `camunda:resolve`,
`camunda:error` and `camunda:escalation`, and their `-without-data` variants.
All regular actions send form data plus button variables; `-without-data`
actions send only button variables. If the schema declares `additionalProperties: false`,
all button variables must also be declared in its `properties` for validation to accept them
(including `decision` in this example).

### Reading and validating variables

The client requests `deserializeValues=false` and decodes both Spin JSON and JSON-serialized
Objects into ordinary form data. Non-JSON serialized Objects are omitted with a warning.
Zero, false and empty strings are preserved. `writeOnly` properties are not loaded.

Null is included in form data when the property's `type`, `enum`, `const`, `oneOf` or
`anyOf` declaration admits it; otherwise it is omitted. This is a lightweight check, not a
full schema evaluator for references or intersecting constraints. The backend preserves submitted
Java nulls for properties explicitly declaring null through these keywords, `allOf`, or local
JSON Pointer references. Other Java nulls remain absent for compatibility. The full schema
validator still enforces intersecting constraints on preserved nulls.

File uploads use base64 data URLs. File variables are currently omitted from form data on read;
file metadata display and download controls are not implemented by this mapping.

The backend validates JSON-serialized Object values from their serialized text without loading
the named Java class. Java Maps and collections are normalized into JSON structures before
validation. Schema enforcement on task completion requires the opt-in configuration below.

## Server-side schema validation

A start event or user task declares its whole-submission validator through an
extension property inside `bpmn:extensionElements`:

```xml
<camunda:properties>
  <camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}" />
</camunda:properties>
```

The submission is checked against the form's schema. Only the
`jsonFormsValidator` extension property enables JSON Forms validation. The older
form-field constraint declaration is no longer supported; migrate existing BPMN
models to the property before redeploying them. No placeholder form field is needed.

### Completing a task without a form

`FormService.submitTaskForm` runs the form handler, and therefore the schema.
`TaskService.complete` does not - that is Camunda's design, `complete` being the formless
path - so a schema is enforced on one route and not the other, including the engine's own
`POST /task/{id}/complete`.

`JsonFormsTaskServicePlugin` closes that. It is **opt-in**, because it changes the behaviour
of an engine API an application may already be calling:

```properties
camunda.jsonforms.validate-on-complete=true
```

The demo enables this property in `demo/src/main/resources/application.yaml`. The plugin
default remains disabled when the property is absent or false. It also applies to
`completeWithVariablesInReturn`; the task still needs one of the validator declarations above.

With it installed, a completion is held to the same schema a submission is: whatever the form
declares `readOnly`, whatever it pins with `const`, and whatever it refuses under
`additionalProperties: false`. A task whose form declares no validator completes exactly as
before.

Validation runs against the **submitted variables**, which is what makes the whole schema
applicable. A task listener on `complete` sees the merged variable scope instead and cannot
tell a submitted value from a process variable that was already there, so it could never
enforce `additionalProperties: false` - the clause that defends a process's own identifiers
from being rewritten by a completion.

### Preserving the submitted values per task

Set `camunda.jsonforms.submission-audit.enabled=true` to keep each accepted
submission as native task-local variables under their original names, plus a
reserved JSON metadata envelope represented by `JsonFormsSubmissionSnapshot`.
Listeners can read both before completion. Local names shadow process values while
the task is active; later form submissions still update the process normally.
Configure the metadata name and exclusions in YAML; transient values are excluded,
and files retain their native content and metadata in local copies. Auditing also enables the declared
validator on covered direct task commands. Use history level `audit` for the
latest snapshot per task or `full` for every revision on the same task.
See [submission auditing](docs/submission-audit.md) for configuration, listener
examples, history queries and retention limits. It defaults to disabled.

### Starting a process without submitting its form

Enable the direct-start guard separately:

```properties
camunda.jsonforms.validate-on-start=true
```

The start and completion properties default to false; the demo enables both. Without the
corresponding property, only the `submit-form` route enforces that form's schema.
The start guard covers starts by key/id and the instantiation builder, including
variables attached to `startBeforeActivity`, `startAfterActivity`, `startTransition`
and their local variables. Tenant selection and authorization use Camunda's own
commands. Validation and the write share a command context. Task completion runs
its engine authorization checks before invoking the validator. Custom validators
should remain free of side effects.

### Resolving tasks, reporting BPMN errors and escalating

Enable the task-action guard separately (the demo enables it):

```yaml
camunda:
  jsonforms:
    validate-on-task-actions: true
```

For user tasks with a declared JSON Forms validator, this guards `resolveTask`,
`handleBpmnError` and `handleEscalation`, including their native REST endpoints.
Validation runs after authorization and before variables are stored or task state
changes. Invalid submissions return HTTP 400 with `validationErrors`.

The default validator uses the same regular form schema for every action. Use an
ordinary payload discriminator and JSON Schema conditionals when different choices
need different fields; the UI can bind a dropdown and button SHOW rules to that
same variable. See [task action validation](docs/task-action-validation.md).
Tasks without validators retain native behavior. This setting defaults to false
and is independent of `validate-on-complete`.

These guards do not intercept message/conditional starts, arbitrary variable writes,
modification or restart APIs. Cockpit administrators can still edit raw variables
when native engine permissions permit it; there is no trusted-UI bypass of action validation.

Server-side schemas are validated with `com.networknt:json-schema-validator:2.0.8`
(Jackson 2, compatible with the Spring Boot dependency management in this project).
Draft 7 is the default; explicit Draft 4, Draft 6, Draft 2019-09 and Draft 2020-12 schemas are also supported.
Submissions use a write context: `readOnly: true` values are refused and `writeOnly: true`
values are accepted. False access annotations do not restrict a value. These rules also apply
inside references, arrays and selected conditional branches. `required` remains independent
of access annotations, matching the previous validator: a required readOnly property cannot
be omitted or submitted, so submission schemas should not declare that combination.
The form service removes writeOnly values recursively when returning task and start form variables,
including nested objects, arrays, references, pattern properties and conditional branches.
Redaction applies to serialized and deserialized Spin JSON and JSON Object variables, and
never changes stored process variables. For alternatives such as `anyOf`, values marked
writeOnly in any evaluated branch are hidden conservatively, even if that branch fails other
constraints. Opaque non-JSON Object variables are omitted because they cannot be inspected.
Redacted deserialized Object values use JSON-shaped maps/lists while retaining the variable's
serialization metadata. Unchanged values and file metadata retain their original types.

A declared JSON form whose schema is missing, unreadable or malformed fails its
form-variable read instead of returning unfiltered values. A valid schema with no
root `properties` exposes no variables. Deployed-form bundles reject unreadable,
empty or malformed JSON parts, including optional parts that exist but are broken.
Form keys selecting both `path` and `deployment` are rejected so rendering and
validation cannot select different sources. The submission policy is configurable: a missing schema logs a warning and
accepts the submission by default. Set `camunda.jsonforms.require-schema=true` to
reject it as a server configuration error before writing. Invalid or unreadable
schema content fails validation regardless of this setting.

Read filtering protects **form-variable routes only**. Raw task/process variables,
variable-instance and history routes, and variables returned by completion or
submission remain engine APIs without this redaction. Applications must restrict
those routes using their own authentication and authorization policy.

Schema errors carry every field failure and an aggregate exception message.
Wrapped validation failures are found throughout the cause chain and return HTTP
400; unrelated engine errors keep the engine mapping. A servlet filter supplies
`Accept-Language` to Jersey/engine validation, restores the prior thread context,
and uses English when no header is present. Unsupported locales fall back to the
base English bundle, never the JVM's language. NetworkNT supplies translations
including German; the plugin adds Bulgarian with a message-key completeness test.

Cockpit and Tasklist use their active `$translate` language for embedded JSON Forms,
including the application's configured language fallback. English and German are
bundled, matching Camunda 7.24's shipped webapp locales. Host messages, buttons,
notifications, accessibility labels and renderer controls have German translations;
form-authored labels and business messages use the deployed form's own catalogs.
The `JSON Forms` tab name and engine-provided task names/assignee IDs remain identifiers.
Language changes update open forms without fetching engine data or discarding drafts.
Requests send the active locale through `Accept-Language` for server validation.

Catalog keys for the host UI use `camundaForms.*`, for example
`{"de":{"camundaForms.refresh":"Neu laden"}}`. Form `translations` override
bundled defaults; Cockpit-wide overrides can be supplied through
`window.camundaJsonFormsCockpit.translations`. Additional installed webapp locales
can supply the same keys, with English as the fallback. This integration does not
change the standalone workflow element or its demo's language behavior.

Standard Draft 7 formats such as `email` are asserted; renderer hints such as `password` and
`binary` remain accepted. File streams require a `format: binary` property (directly, through
local JSON Pointer references, or a composition branch). They are represented by an empty
string during validation, without changing the schema or consuming the stream. This checks
presence and schema structure, not file content or size; string constraints see the empty
placeholder. Use separate upload checks for content and size requirements.
Serialized JSON rejects duplicate keys and trailing content while preserving decimal precision.
Validation errors retain the JsonForms error shape and JSON Pointer instance paths, including
AJV `params.missingProperty` and `params.additionalProperty` for property errors; message
wording and the number/order of errors can differ.

Compiled deployment schemas are cached per validator instance by deployment id and resource
location, with at most 512 entries. Path schemas are reloaded on each submission so edits take
effect immediately. Custom schema sources that can change under the same deployment and
location should override `schemaCacheKey` to return null.

Custom validators extending `DefaultJsonFormsValidator` must update their hook to
`additionalValidations(com.networknt.schema.Schema schema, com.fasterxml.jackson.databind.node.ObjectNode object)`.
The Everit `Validator` argument has been removed. The demo's `LoadRequestValidator` shows
this signature. The hook still runs after successful schema validation. Its compiled schema
may be shared across submissions and must not be modified.

## Developers Documentation

### First time setup

- Install [Java 17 or later](https://www.java.com/en/download/help/download_options.html)
- Install [Maven 3.6](https://maven.apache.org/install.html)
- Clone this repository

```bash
git clone https://github.com/kchobantonov/camunda-jsonforms-plugin
```

### Build & Testing

The UI uses the published JSON Forms Svelte `2.0.0` releases. Follow the
[UI setup](plugin-ui/README.md) for Node and pnpm requirements. Maven and Docker
builds install the registry dependencies from the committed lockfile; no sibling
checkout or local renderer preparation is needed.

```bash
mvn clean install
```

### Variable mapping tests

```bash
pnpm --dir plugin-ui/packages/camunda test
mvn -pl plugin test
```

The shared cases in `plugin-ui/packages/camunda/spec/variable-mapping.json` contain complete
object-root form schemas, form data and expected REST variables. UI tests check encoding,
reading, submission and schema errors; Maven copies the same cases into its test resources.
Camunda engine tests pass those payloads through `VariableValueDto`, submit deployed BPMN
user tasks, and check stored types, values and serialized readback.

Coverage includes primitives, Spin JSON, typed ArrayLists, ordered sets, maps, Java arrays,
optional nulls, file bytes and metadata, invalid item types and duplicate unique items.
Serialized Object formats other than JSON are rejected. BPMN expressions exercise both Java
collection and Spin APIs, and a service task verifies transient variables disappear at the
next wait state. The completion-property tests load the actual Spring configuration with
`validate-on-complete` unset, false and true, then verify invalid submissions, correction and
resubmission, and tasks without validators. These are in-memory Camunda engine tests, not
HTTP-server integration tests.

### Run Demo project

```bash
cd demo
mvn spring-boot:run
```

### Docker

The Dockerfiles build the Camunda 7.24 Community Tomcat runtime from its distribution
archive using Camunda's upstream image build approach, then add JSON Forms and
updated versions of its separate invoice demo. No prebuilt Camunda image is needed. They include the current Svelte
component, Cockpit integration, server validation and optional submission auditing.
The history and Keycloak variants layer their integrations on the same base.

The build installs the published renderer releases from the lockfile. Run the
following commands from the repository root. All three variants use the Docker Hub
repository `kchobantonov/camunda-bpm-platform-jsonforms`, with separate tags:

| Variant | Dockerfile | Example tag |
| --- | --- | --- |
| JSON Forms | `Dockerfile` | `tomcat-7.24.0-jsonforms-0.0.1` |
| JSON Forms + history | `Dockerfile-history` | `tomcat-7.24.0-jsonforms-0.0.1-history` |
| JSON Forms + history + Keycloak | `Dockerfile-history-keycloak` | `tomcat-7.24.0-jsonforms-0.0.1-history-keycloak` |

Here `7.24.0` is the Camunda version and `0.0.1` is the integration release
version, matching the Maven release version. Maven currently uses `0.0.1-SNAPSHOT`;
for development images, use `0.0.1-SNAPSHOT` in the tag as well, and reserve `0.0.1`
for the release. For a new integration release on the same Camunda runtime,
increment only the integration version, for example to `0.0.2`. Keep released
version tags unchanged for reproducible deployments.

Build and publish the three images:

```sh
IMAGE=kchobantonov/camunda-bpm-platform-jsonforms
TAG=tomcat-7.24.0-jsonforms-0.0.1

docker build -f Dockerfile -t "$IMAGE:$TAG" .
docker build -f Dockerfile-history -t "$IMAGE:$TAG-history" .
docker build -f Dockerfile-history-keycloak -t "$IMAGE:$TAG-history-keycloak" .

docker login
docker push "$IMAGE:$TAG"
docker push "$IMAGE:$TAG-history"
docker push "$IMAGE:$TAG-history-keycloak"
```

Optionally publish `tomcat-7.24.0` as a moving tag for the latest base JSON Forms
integration on that Camunda version:

```sh
docker tag "$IMAGE:$TAG" "$IMAGE:tomcat-7.24.0"
docker push "$IMAGE:tomcat-7.24.0"
```

Run the base image (append `-history` to the tag for the history variant):

```sh
docker run --rm -p 8080:8080 "$IMAGE:$TAG"
```

#### Configure an external Keycloak instance

The Keycloak variant reads its connection settings at runtime, so the same image
can connect to different Keycloak instances without rebuilding. Create a local
`keycloak.env` file with your realm and client settings:

```dotenv
KEYCLOAK_ISSUER_URL=https://identity.example.com/realms/myrealm
KEYCLOAK_ADMIN_URL=https://identity.example.com/admin/realms/myrealm
KEYCLOAK_CLIENT_ID=camunda-identity-service
KEYCLOAK_CLIENT_SECRET=replace-with-your-client-secret
KEYCLOAK_ADMINISTRATOR_GROUP_NAME=camunda-admin
```

The URLs, client ID and client secret are required. The administrator group defaults
to `camunda-admin`. Keep the environment file out of version control and the image.
Configure the client, realm users/groups and authorizations on your Keycloak server.

```sh
docker run --rm -p 8080:8080 \
  --env-file /path/to/keycloak.env \
  "$IMAGE:$TAG-history-keycloak"
```

This variant provides Keycloak identity-provider integration for Camunda users and
groups. Browser-based SSO/OIDC login requires additional configuration and implementation.

Open <http://localhost:8080/camunda>. These images retain the standalone Tomcat
runtime; they do not include the Spring Boot demo. See [Docker configuration](docs/docker.md)
for image variants, native engine settings, authentication, renderer inputs and
Keycloak credentials supplied at runtime.

### Releases

Follow the [Maven, npm and Docker release procedure](docs/releasing.md) for registry
setup, release-version preparation, verification, tagging, publishing, first npm
bootstrap, partial-release recovery and the next SNAPSHOT cycle.

One Git tag coordinates the integration version across Maven Central, the public
workflow npm package, and all three Docker variants. The Camunda runtime version
is independent. The demo and coverage Maven modules and internal UI npm packages
are not published. See [workflow usage](plugin-ui/packages/camunda-jsonforms-workflow/README.md)
for the standalone component's installation and registration API.

### Code quality and coverage

Use `mvn spotless:apply` to format Java sources/imports and reactor POMs. Run
`mvn spotless:check checkstyle:check` for a quick source/API check. Vite+ remains
the frontend formatter; `pnpm --dir plugin-ui format` repairs its formatting.

`mvn clean verify` enforces the formatting/import/Javadoc rules, runs tests with
JaCoCo and Vitest V8 coverage, and generates API documentation. GitHub CI uploads
the resulting reports. See [quality rules and commands](config/README.md) and
[coverage report locations](coverage/README.md).

### Continuous Integration

The Camunda JSONForms Plugin project is built and tested via Github actions on Linux.

Current status: ![Build status](https://github.com/kchobantonov/camunda-jsonforms-plugin/actions/workflows/maven.yml/badge.svg?branch=master)

Open [camunda-jsonforms.code-workspace](camunda-jsonforms.code-workspace) in VS Code to put the UI workspace first for Fallow analysis.

## Form definitions and workflow hosts

A form key can explicitly select an editor-compatible `.form.json` definition;
keys selecting a stem retain the existing sibling-file convention. See
[form resource definitions](docs/form-resources.md) for inline/referenced parts,
server validation, fallback loading and model configuration.

The `/workflow/` demo offers four process choices: `public-parallel-review` and
`parallel-review` have JSON Forms start forms; their `-task-first` variants start
without a form and then reach form tasks. Public choices work anonymously;
secured choices show a login page using the same Camunda session as Tasklist and
Cockpit. All four split into Review request and Approve budget before joining at
Confirm outcome. Task priorities keep Review ahead of Budget. The public examples
use `.form.json` definitions; the secured examples use legacy form stems.

The sidebar's `<camunda-jsonforms-appearance>` settings panel changes presentation
live without engine requests or lost drafts. It includes presets, colours,
fonts, radius, density, language, error visibility, custom CSS and embed markup.
Informational workflow notices can be dismissed.

Anonymous `/engine-rest` requests run as the restricted `workflow-guest` identity,
not an empty engine authentication. Only the two public processes receive guest
permissions. Direct anonymous starts are limited to the public task-first
definition; start-form processes continue to use validated form submission. Supplied credentials must verify and cannot fall back to the guest;
the native authentication filter clears the identity after each request. These
permissions are demo application policy, not part of the plugin. Public-demo
history access is used only to verify completion, never to populate form fields.

See the [web-component API](plugin-ui/packages/camunda-jsonforms-ui/README.md)
for every attribute/property, transport events, host configuration and Cockpit
defaults. The implementation remains Svelte/shadcn; React/Ant Design widgets,
theme tokens and business-specific controls are not copied into this project.
