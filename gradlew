#!/usr/bin/env bash
# Gradle wrapper (unix). Bootstraps Gradle using gradle-wrapper.jar.
set -euo pipefail

APP_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GRADLE_WRAPPER_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

JAVA_OPTS="${JAVA_OPTS:-}"

if [ -n "${JAVA_HOME:-}" ]; then
  JAVA="$JAVA_HOME/bin/java"
else
  JAVA=java
fi

"$JAVA" $JAVA_OPTS -jar "$GRADLE_WRAPPER_JAR" "$@"
