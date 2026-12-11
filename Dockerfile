ARG VERSION=7.24.0
ARG DISTRO=tomcat
ARG SNAPSHOT=false
ARG ALPINE_VERSION=3.24

# Assemble the Community distribution using Camunda's upstream image build flow.
FROM alpine:${ALPINE_VERSION} AS builder
ARG VERSION
ARG DISTRO
ARG SNAPSHOT
ARG MAVEN_PROXY_HOST
ARG MAVEN_PROXY_PORT
ARG MAVEN_PROXY_USER
ARG MAVEN_PROXY_PASSWORD
ARG POSTGRESQL_VERSION
ARG MYSQL_VERSION
ARG JMX_PROMETHEUS_VERSION=1.0.1
ARG CAMUNDA_DISTRO_URL
ENV EE=false
RUN test "${DISTRO}" = "tomcat" || (echo "JSON Forms images support DISTRO=tomcat only" >&2; exit 1)
RUN apk add --no-cache bash ca-certificates maven tar wget xmlstarlet
COPY docker-camunda-bpm-platform/settings.xml docker-camunda-bpm-platform/download.sh docker-camunda-bpm-platform/camunda-tomcat.sh /tmp/
RUN --mount=type=secret,id=maven_settings,target=/tmp/maven-settings.xml \
    chmod +x /tmp/download.sh && /tmp/download.sh
COPY docker-camunda-bpm-platform/camunda-lib.sh /camunda/
COPY docker-camunda-bpm-platform/LICENSE.camunda /camunda/LICENSE.docker-camunda
RUN chmod +x /camunda/camunda.sh

FROM alpine:${ALPINE_VERSION} AS camunda-runtime
ARG VERSION
ENV CAMUNDA_VERSION=${VERSION}
ENV DB_DRIVER=""
ENV DB_URL=""
ENV DB_USERNAME=""
ENV DB_PASSWORD=""
ENV DB_CONN_MAXACTIVE=20
ENV DB_CONN_MINIDLE=5
ENV DB_CONN_MAXIDLE=20
ENV DB_VALIDATE_ON_BORROW=false
ENV DB_VALIDATION_QUERY="SELECT 1"
ENV SKIP_DB_CONFIG=""
ENV WAIT_FOR=""
ENV WAIT_FOR_TIMEOUT=30
ENV TZ=UTC
ENV DEBUG=false
ENV JAVA_OPTS=""
ENV JMX_PROMETHEUS=false
ENV JMX_PROMETHEUS_CONF=/camunda/javaagent/prometheus-jmx.yml
ENV JMX_PROMETHEUS_PORT=9404
EXPOSE 8080 8000 9404
RUN apk add --no-cache bash ca-certificates curl "openjdk17-jre-headless>=17.0.21.1_p2-r0" tzdata tini xmlstarlet && \
    curl -fsSL -o /usr/local/bin/wait-for-it.sh \
      https://raw.githubusercontent.com/vishnubob/wait-for-it/a454892f3c2ebbc22bd15e446415b8fcb7c1cfa4/wait-for-it.sh && \
    chmod +x /usr/local/bin/wait-for-it.sh
RUN addgroup -g 1000 -S camunda && \
    adduser -u 1000 -S camunda -G camunda -h /camunda -s /bin/bash -D camunda
WORKDIR /camunda
COPY --chown=camunda:camunda --from=builder /camunda/ /camunda/
USER camunda
ENTRYPOINT ["/sbin/tini", "--"]
CMD ["./camunda.sh"]

FROM node:22.22.0-bookworm AS tools
WORKDIR /tools
COPY docker-camunda-bpm-platform/package.json docker-camunda-bpm-platform/package-lock.json ./
RUN npm ci --omit=dev

FROM maven:3.9.6-eclipse-temurin-17 AS compiler
WORKDIR /usr/local/src
COPY . .
RUN mvn -B -pl plugin -am -Pdocker -DskipTests package
RUN javac -cp "$(cat plugin/target/docker-classpath.txt)" -d plugin/target/docker-example-classes docker-camunda-bpm-platform/camunda-invoice/java/org/camunda/bpm/example/invoice/InvoiceProcessApplication.java
COPY --from=tools /tools/node_modules/ /usr/local/src/docker-camunda-bpm-platform/node_modules/
RUN plugin-ui/node/node docker-camunda-bpm-platform/scripts/prepare-overlay.mjs /usr/local/src /jsonforms-overlay

##### FINAL IMAGE #####

# Enhance the locally assembled Camunda runtime.
FROM camunda-runtime
USER root
COPY --chown=camunda:camunda --from=compiler /jsonforms-overlay/ /camunda/
COPY docker-camunda-bpm-platform/scripts/install-tomcat.mjs /tmp/jsonforms-tools/install-tomcat.mjs
COPY --from=tools /tools/node_modules/ /tmp/jsonforms-tools/node_modules/
RUN apk add --no-cache --virtual .jsonforms-installer nodejs && \
    node /tmp/jsonforms-tools/install-tomcat.mjs /camunda && \
    rm -rf /tmp/jsonforms-tools && \
    apk del .jsonforms-installer
USER camunda
