#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

# Load local .env if present
if [ -f ".env" ]; then
  set -a
  # shellcheck disable=SC1091
  source ".env"
  set +a
fi

# Prefer JDK 21 when system default Java is newer (Kotlin 2.0.x / Gradle 8.11 target JVM 21)
if [ -z "${JAVA_HOME:-}" ]; then
  for candidate in "$HOME"/.jdks/jbr-21* "$HOME"/.jdks/*21* /usr/lib/jvm/java-21*; do
    if [ -x "$candidate/bin/java" ]; then
      export JAVA_HOME="$candidate"
      break
    fi
  done
fi

echo "Usando JAVA_HOME=${JAVA_HOME:-$(which java)}"
exec ./gradlew run --no-daemon
