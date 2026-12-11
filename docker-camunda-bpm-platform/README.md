# Camunda Tomcat image assembly

All three root Dockerfiles build the Community Tomcat distribution directly and
then add JSON Forms. See [Docker configuration](../docs/docker.md) for build/run
instructions and settings. See the [server Maven guide](../plugin/README.md) for
Spring Boot integration and [release instructions](../README.md#releases) for
publishing the images.

- `download.sh` installs the versioned distribution, JDBC drivers and JMX agent.
- `camunda-tomcat.sh` and `camunda-lib.sh` provide the upstream runtime behavior.
- `scripts/prepare-overlay.mjs` separates engine, REST and Cockpit artifacts.
- `scripts/install-tomcat.mjs` adapts the distribution's descriptors.
- `camunda-invoice` contains the updated example and process-application bootstrap.
- `history` contains optional history-plugin webapp configurations.

The Docker runtime and shell scripts are adapted from
[Camunda upstream revision 8d108f2130178cbfdbbea802bf5087b38bd5c765](https://github.com/camunda/docker-camunda-bpm-platform/tree/8d108f2130178cbfdbbea802bf5087b38bd5c765),
under the included [Apache 2.0 license](LICENSE.camunda). Local changes use the public
CE download-center archive for releases, Maven Central for release metadata,
optional BuildKit secret Maven settings, absolute build-repository paths and no
shell command tracing. Driver overrides and snapshot Maven resolution remain.
The runtime uses upstream Alpine 3.24 and Java 17 packaging and startup defaults.
Image preparation and descriptor edits use JavaScript; no Python is required.

The Run/WildFly scripts and old Keycloak XML are reference material; these images
support Tomcat only. Keycloak configuration uses the standalone runtime adapter.
