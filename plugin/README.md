# Camunda JSON Forms server plugin

The server integration for Camunda 7: JSON Forms resources, submission validation,
form-variable filtering, Tasklist/Cockpit integration, and optional task submission
auditing. The JAR includes the compiled form and workflow web components; a server
application does not need an npm installation or its own frontend build.

[Project overview](../README.md) · [Workflow component](../plugin-ui/packages/camunda-jsonforms-workflow/README.md) · [Runnable demo](../demo/README.md)

## Choose a runtime

| Runtime | Integration |
| --- | --- |
| Spring Boot application | Add the Maven dependency and `@EnableJsonForms` as shown below |
| Standalone Camunda Tomcat | Use the [Docker images](../docs/docker.md), which assemble the required engine, REST and webapp integrations |

The current build targets Camunda `7.24.0`, Spring Boot `3.4.5`, Java 17, and Jakarta
web APIs. The host supplies Camunda's engine, REST/webapp starters, and Spin support.
The [demo POM](../demo/pom.xml) shows a complete host application, including its
JSON Spin data format and database driver.

## Install the Maven package

Add this dependency to an existing compatible Camunda Spring Boot application:

```xml
<dependency>
  <groupId>io.github.kchobantonov</groupId>
  <artifactId>camunda-jsonforms-plugin</artifactId>
  <version>0.0.1</version>
</dependency>
```

`0.0.1` is the release example; use a version that has actually been published to
Maven Central. Development checkouts use a `-SNAPSHOT` version. Before the first release,
install it locally from the repository root:

```sh
mvn -B -pl plugin -am -DskipBrowserTests=true clean install
```

Then use the version from the [parent POM](../pom.xml) in the dependency
(`0.0.1-SNAPSHOT` for the initial development cycle). Maven builds the required UI assets and
installs the parent/build POMs as well as the plugin. The normal full check is
`mvn clean verify`; see [build and release instructions](../README.md#releases).

## Enable the Spring integration

Add `@EnableJsonForms` to your Camunda application's configuration:

```java
import io.github.kchobantonov.camunda.jsonforms.spring.EnableJsonForms;
import io.github.kchobantonov.camunda.jsonforms.plugin.JsonFormsPathResourceResolver;
import org.springframework.context.annotation.Bean;
import org.camunda.bpm.spring.boot.starter.annotation.EnableProcessApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableProcessApplication
@EnableJsonForms
public class Application {
    @Bean
    public JsonFormsPathResourceResolver jsonFormsPathResourceResolver() {
        // This application uses deployment-backed forms only.
        return path -> null;
    }

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
```

The application must provide a `JsonFormsPathResourceResolver` bean. The example
returns no filesystem/path resources because it uses `?deployment=` form keys;
deployed resources are still resolved from the engine. For `?path=` forms, supply
a resolver that reads the intended resources and configure the corresponding
static-resource mounts; [the demo implementation](../demo/src/main/java/io/github/kchobantonov/camunda/jsonforms/demo/config/StaticResourceConfiguration.java)
shows the folder-backed setup.

The annotation imports the form services, parser, validator, locale filter, and
REST integration. If your application provides its own `CamundaJerseyResourceConfig`,
include the JSON Forms exception handlers in that configuration; the plugin's
REST configuration bean is conditional on a missing host bean. See
[the supplied REST configuration](src/main/java/io/github/kchobantonov/camunda/jsonforms/plugin/JsonFormsCamundaJerseyResourceConfig.java).

## Deploy a form

For a new form, create `src/main/resources/forms/request.form.json`:

```json
{
  "schema": {
    "type": "object",
    "properties": {
      "name": { "type": "string", "minLength": 1 }
    },
    "required": ["name"],
    "additionalProperties": false
  },
  "uischema": {
    "type": "VerticalLayout",
    "elements": [
      { "type": "Control", "scope": "#/properties/name" },
      { "type": "Button", "label": "Start request", "action": "camunda:submit" }
    ]
  }
}
```

Inside an executable BPMN process, reference it from a start event:

```xml
<bpmn:startEvent
    xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
    xmlns:camunda="http://camunda.org/schema/1.0/bpmn"
    id="start"
    camunda:formKey="embedded:app:webjars/forms/jsonforms.html?deployment=forms/request.form.json">
  <bpmn:extensionElements>
    <camunda:properties>
      <camunda:property name="jsonFormsValidator" value="${jsonFormsValidator}" />
    </camunda:properties>
  </bpmn:extensionElements>
</bpmn:startEvent>
```

Deploy the JSON and BPMN resources together. With a process application, include
`src/main/resources/META-INF/processes.xml`:

```xml
<process-application xmlns="http://www.camunda.org/schema/1.0/ProcessApplication">
  <process-archive name="forms">
    <properties>
      <property name="isDeleteUponUndeploy">false</property>
      <property name="isScanForProcessDefinitions">true</property>
      <property name="additionalResourceSuffixes">json</property>
      <property name="isDeployChangedOnly">false</property>
    </properties>
  </process-archive>
</process-application>
```

User tasks use the same form-key/validator pattern with their own form definition.
Use `camunda:complete` for a completion button in a task form. Top-level schema
properties map to Camunda process variables: the example stores a variable named
`name`. Redeploy the complete form bundle when a referenced resource changes.

Sibling `.schema.json`/`.uischema.json` files and filesystem-backed definitions are
also supported. See [form resources](../docs/form-resources.md) and
[variable mapping](../README.md#form-variables).

## Configure validation and auditing

The default validator is declared per BPMN start event or user task through the
`jsonFormsValidator` extension property. To guard native engine operations as well
as form submissions, enable the corresponding options:

```yaml
camunda:
  jsonforms:
    require-schema: true
    validate-on-start: true
    validate-on-complete: true
    validate-on-task-actions: true
    submission-audit:
      enabled: false
```

All four validation switches above default to `false`; auditing is also disabled
by default. `require-schema` makes a missing submission schema an error. The other
switches guard direct process starts, task completion, and resolve/error/escalation
respectively for BPMN elements with a declared validator. They do not declare a
validator on otherwise unconfigured BPMN elements.

Form-variable reads filter undeclared variables and redact `writeOnly` values.
Submissions refuse `readOnly` values. Invalid submissions return validation errors
through the registered REST handlers. Auditing can retain accepted task-local
snapshots independently of accumulated process variables.

See [validation semantics](../README.md#server-side-schema-validation),
[task action validation](../docs/task-action-validation.md), and
[submission auditing](../docs/submission-audit.md) for the precise scope and options.
For renderer defaults, configure `camunda.jsonforms.tasklist.config` and
`camunda.jsonforms.cockpit.config`; see [the demo configuration](../demo/src/main/resources/application.yaml).

## Use the installed UI

Open Tasklist/Cockpit under your application's configured Camunda webapp path
(`/camunda` in the demo). Their form component and assets are supplied by this JAR.

For an external application that starts/resumes processes and follows user tasks,
install the [public workflow web component](../plugin-ui/packages/camunda-jsonforms-workflow/README.md)
and point its `url` at this server's REST base. The host application supplies login,
permissions, CSRF handling and, for cross-origin pages, CORS configuration.

## Maintain and migrate

Run the reactor from the repository root with `mvn clean verify`. Use
`-DskipBrowserTests=true` when browser checks are intentionally omitted; core
frontend checks and Java tests still run. Releases publish this JAR, sources,
Javadoc, its parent POM and the build-order `plugin-ui` POM. The demo and coverage helper are not published.

The Maven group and Java package prefix are now `io.github.kchobantonov`.
Existing integrations using `com.github.kchobantonov` must update imports and class
names in custom validators, engine/Spring configuration, SPI files and BPMN delegates.

[Release procedure](../docs/releasing.md) · [Frontend maintenance](../plugin-ui/README.md) · [Docker configuration](../docs/docker.md)

See [Java/POM quality rules](../config/README.md) for formatting/import/Javadoc checks
and [coverage reports](../coverage/README.md) for the server and aggregate reports.
