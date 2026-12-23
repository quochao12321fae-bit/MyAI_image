#!/usr/bin/env bash
# Retry Gradle only for dependency/plugin resolution or transport failures.
# Compilation, Kotlin, native, and test failures are returned immediately.
set -uo pipefail

if [[ "$#" -eq 0 ]]; then
  echo "Usage: $0 <gradle-task> [gradle-task ...]" >&2
  exit 2
fi

log_file="$(mktemp "${TMPDIR:-/tmp}/myai-gradle.XXXXXX.log")"
trap 'rm -f "$log_file"' EXIT

max_attempts=4
base_delay_seconds=10

for ((attempt = 1; attempt <= max_attempts; attempt++)); do
  : > "$log_file"

  if (( attempt == 1 )); then
    gradle_args=("$@")
  else
    gradle_args=(--refresh-dependencies "$@")
  fi

  set +e
  ./gradlew "${gradle_args[@]}" --no-daemon 2>&1 | tee "$log_file"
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

  if (( attempt == max_attempts )); then
    echo "Gradle dependency/plugin resolution still fails after $max_attempts attempts." >&2
    exit "$status"
  fi

  delay_seconds=$((base_delay_seconds << (attempt - 1)))
  echo "Gradle dependency/plugin resolution failed (attempt $attempt/$max_attempts). Retrying in ${delay_seconds}s with refreshed dependencies..." >&2
  sleep "$delay_seconds"
done
