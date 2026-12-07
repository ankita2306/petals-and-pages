#!/bin/sh
set -eu
cd "$(dirname "$0")"
unset JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS MAVEN_OPTS MVNW_USERNAME MVNW_PASSWORD
export MAVEN_USER_HOME="$PWD/.tools/maven"
export MVNW_REPOURL="https://maven-central.storage-download.googleapis.com/maven2"
if [ "$(uname -s)" = Darwin ]; then
  export MAVEN_OPTS="-Djavax.net.ssl.trustStoreType=KeychainStore -Djavax.net.ssl.trustStore=NONE"
fi
exec sh ./mvnw -s .mvn/public-settings.xml -gs .mvn/public-settings.xml -Dmaven.repo.local=.m2 spring-boot:run "$@"
