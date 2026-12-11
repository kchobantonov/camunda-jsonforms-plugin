#!/bin/sh -e
# Adapted from Camunda upstream; see README.md for revision and local changes.

# WildFly EE10 is published as a classified variant of the same base wildfly
# distro artifact (classifier "ee10"), not as a separate Maven artifactId -
# see distro/wildfly/distro/pom.xml (attach-distro-ee10 execution) in the
# camunda-bpm-platform(-ee)-maintenance repos. Resolve the base artifactId and
# the classifier separately so the Nexus lookup below targets the right GAV.
case ${DISTRO} in
    wildfly-ee10)
        BASE_DISTRO="wildfly"
        CLASSIFIER="ee10"
        ;;
    *)
        BASE_DISTRO="${DISTRO}"
        CLASSIFIER=""
        ;;
esac

# Determine nexus URL parameters
if [ "${EE}" = "true" ]; then
    echo "Downloading Camunda ${VERSION} Enterprise Edition for ${DISTRO}"
    REPO="private"
    NEXUS_GROUP="private"
    ARTIFACT="camunda-bpm-ee-${BASE_DISTRO}"
    if [ "${DISTRO}" = "run" ]; then
      ARTIFACT="camunda-bpm-run-ee"
    fi
    ARTIFACT_VERSION="${VERSION}-ee"
else
    echo "Downloading Camunda ${VERSION} Community Edition for ${DISTRO}"
    REPO="camunda-bpm"
    NEXUS_GROUP="public"
    ARTIFACT="camunda-bpm-${BASE_DISTRO}"
    ARTIFACT_VERSION="${VERSION}"
fi

# Determine if SNAPSHOT repo and version should be used
if [ ${SNAPSHOT} = "true" ]; then
    # CE artefacts are public, EE require forced authentication via virtual repository (private)
    # preemptively sending them in settings.xml would fail CE builds
    if [ "${EE}" = "false" ]; then
        REPO="${REPO}-snapshots"
    fi
    ARTIFACT_VERSION="${VERSION}-SNAPSHOT"
fi

# Determine artifact group, all wildfly version have the same group
case ${DISTRO} in
    wildfly*) GROUP="wildfly" ;;
    *) GROUP="${DISTRO}" ;;
esac
ARTIFACT_GROUP="org.camunda.bpm.${GROUP}"

# Download distro from nexus

PROXY=""
if [ -n "$MAVEN_PROXY_HOST" ] ; then
	PROXY="-DproxySet=true"
	PROXY="$PROXY -Dhttp.proxyHost=$MAVEN_PROXY_HOST"
	PROXY="$PROXY -Dhttps.proxyHost=$MAVEN_PROXY_HOST"
	if [ -z "$MAVEN_PROXY_PORT" ] ; then
		echo "ERROR: MAVEN_PROXY_PORT must be set when MAVEN_PROXY_HOST is set"
		exit 1
	fi
	PROXY="$PROXY -Dhttp.proxyPort=$MAVEN_PROXY_PORT"
	PROXY="$PROXY -Dhttps.proxyPort=$MAVEN_PROXY_PORT"
	echo "PROXY set Maven proxyHost and proxyPort"
	if [ -n "$MAVEN_PROXY_USER" ] ; then
		PROXY="$PROXY -Dhttp.proxyUser=$MAVEN_PROXY_USER"
		PROXY="$PROXY -Dhttps.proxyUser=$MAVEN_PROXY_USER"
		echo "PROXY set Maven proxyUser"
	fi
	if [ -n  "$MAVEN_PROXY_PASSWORD" ] ; then
		PROXY="$PROXY -Dhttp.proxyPassword=$MAVEN_PROXY_PASSWORD"
		PROXY="$PROXY -Dhttps.proxyPassword=$MAVEN_PROXY_PASSWORD"
		echo "PROXY set Maven proxyPassword"
	fi
fi

CLASSIFIER_OPTION=""
DISTRO_FILE_SUFFIX=""
if [ -n "${CLASSIFIER}" ]; then
    CLASSIFIER_OPTION="-Dclassifier=${CLASSIFIER}"
    DISTRO_FILE_SUFFIX="-${CLASSIFIER}"
fi

MAVEN_SETTINGS=/tmp/settings.xml
if [ -f /tmp/maven-settings.xml ]; then MAVEN_SETTINGS=/tmp/maven-settings.xml; fi
if [ -n "${CAMUNDA_DISTRO_URL:-}" ] || [ "${SNAPSHOT}" = "false" ]; then
    # CE release archives remain public in the download center; the former
    # Artifactory distribution endpoint now requires authentication.
    distro_url="${CAMUNDA_DISTRO_URL:-https://downloads.camunda.cloud/release/camunda-bpm/${DISTRO}/${VERSION%.*}/camunda-bpm-${DISTRO}-${VERSION}.tar.gz}"
    cambpm_distro_file=/tmp/camunda-distro.tar.gz
    wget -O "$cambpm_distro_file" "$distro_url"
else
    mvn dependency:get -U -B --global-settings "$MAVEN_SETTINGS" -Dmaven.repo.local=/m2-repository \
        $PROXY \
        -DremoteRepositories="camunda-nexus::::https://artifacts.camunda.com/artifactory/${REPO}/" \
        -DgroupId="${ARTIFACT_GROUP}" -DartifactId="${ARTIFACT}" \
        -Dversion="${ARTIFACT_VERSION}" -Dpackaging="tar.gz" ${CLASSIFIER_OPTION} -Dtransitive=false
    cambpm_distro_file=$(find /m2-repository -name "${ARTIFACT}-${ARTIFACT_VERSION}${DISTRO_FILE_SUFFIX}.tar.gz" -print | head -n 1)
fi
# Unpack distro to /camunda directory
mkdir -p /camunda
case ${DISTRO} in
    run*) tar xzf "$cambpm_distro_file" -C /camunda;;
    *)    tar xzf "$cambpm_distro_file" -C /camunda server --strip 2;;
esac
cp /tmp/camunda-${GROUP}.sh /camunda/camunda.sh

# Release metadata and drivers are on Maven Central. Snapshot metadata uses
# the same repository (and optional secret settings) as the distribution.
metadata_repository=https://repo.maven.apache.org/maven2
if [ "${SNAPSHOT}" = "true" ]; then
    metadata_repository="https://artifacts.camunda.com/artifactory/${REPO}/"
fi
mvn dependency:get -U -B --global-settings "$MAVEN_SETTINGS" -Dmaven.repo.local=/m2-repository \
    $PROXY \
    -DremoteRepositories="camunda-nexus::::${metadata_repository}" \
    -DgroupId="org.camunda.bpm" -DartifactId="camunda-database-settings" \
    -Dversion="${ARTIFACT_VERSION}" -Dpackaging="pom" -Dtransitive=false
cambpmdbsettings_pom_file=$(find /m2-repository -name "camunda-database-settings-${ARTIFACT_VERSION}.pom" -print | head -n 1)
if [ -z "$MYSQL_VERSION" ]; then
    MYSQL_VERSION=$(xmlstarlet sel -t -v //_:version.mysql $cambpmdbsettings_pom_file)
fi
if [ -z "$POSTGRESQL_VERSION" ]; then
    POSTGRESQL_VERSION=$(xmlstarlet sel -t -v //_:version.postgresql $cambpmdbsettings_pom_file)
fi

mvn dependency:copy -B --global-settings "$MAVEN_SETTINGS" -Dmaven.repo.local=/m2-repository \
    $PROXY \
    -Dartifact="com.mysql:mysql-connector-j:${MYSQL_VERSION}:jar" \
    -DoutputDirectory=/tmp/
mvn dependency:copy -B --global-settings "$MAVEN_SETTINGS" -Dmaven.repo.local=/m2-repository \
    $PROXY \
    -Dartifact="org.postgresql:postgresql:${POSTGRESQL_VERSION}:jar" \
    -DoutputDirectory=/tmp/

case ${DISTRO} in
    wildfly*)
        cat <<-EOF > batch.cli
batch
embed-server --std-out=echo

module add --name=com.mysql.mysql-connector-j --slot=main --resources=/tmp/mysql-connector-j-${MYSQL_VERSION}.jar --dependencies=javax.transaction.api
/subsystem=datasources/jdbc-driver=mysql:add(driver-name="mysql",driver-module-name="com.mysql.mysql-connector-j",driver-xa-datasource-class-name=com.mysql.cj.jdbc.MysqlXADataSource)

module add --name=org.postgresql.postgresql --slot=main --resources=/tmp/postgresql-${POSTGRESQL_VERSION}.jar --dependencies=javax.transaction.api
/subsystem=datasources/jdbc-driver=postgresql:add(driver-name="postgresql",driver-module-name="org.postgresql.postgresql",driver-xa-datasource-class-name=org.postgresql.xa.PGXADataSource)

run-batch
EOF
        /camunda/bin/jboss-cli.sh --file=batch.cli
        rm -rf /camunda/standalone/configuration/standalone_xml_history/current/*
        ;;
    run*)
        cp /tmp/mysql-connector-j-${MYSQL_VERSION}.jar /camunda/configuration/userlib
        cp /tmp/postgresql-${POSTGRESQL_VERSION}.jar /camunda/configuration/userlib
        ;;
    tomcat*)
        cp /tmp/mysql-connector-j-${MYSQL_VERSION}.jar /camunda/lib
        cp /tmp/postgresql-${POSTGRESQL_VERSION}.jar /camunda/lib
        # remove default CATALINA_OPTS from environment settings
        echo "" > /camunda/bin/setenv.sh
        ;;
esac

# download Prometheus JMX Exporter. 
# Details on https://blog.camunda.com/post/2019/06/camunda-bpm-on-kubernetes/
mvn dependency:copy -B --global-settings "$MAVEN_SETTINGS" -Dmaven.repo.local=/m2-repository \
    $PROXY \
    -Dartifact="io.prometheus.jmx:jmx_prometheus_javaagent:${JMX_PROMETHEUS_VERSION}:jar" \
    -DoutputDirectory=/tmp/

mkdir -p /camunda/javaagent
cp /tmp/jmx_prometheus_javaagent-${JMX_PROMETHEUS_VERSION}.jar /camunda/javaagent/jmx_prometheus_javaagent.jar
