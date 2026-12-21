#!/usr/bin/env bash
# Retry Gradle exactly once only for dependency/plugin resolution or transport failures.
# Compilation, Kotlin, native, and test failures are returned immediately without retry.
set -uo pipefail

if [[ "$#" -eq 0 ]]; then
  echo "Usage: $0 <gradle-task> [gradle-task ...]" >&2
  exit 2
fi

log_file="$(mktemp "${TMPDIR:-/tmp}/myai-gradle.XXXXXX.log")"
trap 'rm -f "$log_file"' EXIT

set +e
./gradlew "$@" --no-daemon 2>&1 | tee "$log_file"
status=${PIPESTATUS[0]}
set -e

if [[ "$status" -eq 0 ]]; then
  exit 0
fi

if ! grep -Eiq \
  'could not resolve plugin artifact|plugin repositories|plugin .* was not found|could not (get|head|download)|unknownhostexception|connect timed out|connection reset|temporary failure in name resolution|status code 5[0-9]{2}' \
  "$log_file"; then
  echo "Gradle failed outside a dependency-resolution/network error; not retrying." >&2
  exit "$status"
fi

echo "Gradle dependency/plugin resolution failed. Retrying once with refreshed dependencies..." >&2
sleep 5
exec ./gradlew --refresh-dependencies "$@" --no-daemon
