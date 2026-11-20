#!/usr/bin/env bash
set -euo pipefail

# Inspect the Android Gradle Plugin's actual task names before invoking one.
TASKS="$(gradle :baselineprofile:tasks --all --console=plain)"
printf '%s\n' "$TASKS"

gradle :app:generateBaselineProfile --no-daemon

if printf '%s\n' "$TASKS" | grep -Eq 'connectedBenchmarkReleaseAndroidTest'; then
  gradle :baselineprofile:connectedBenchmarkReleaseAndroidTest --no-daemon
elif printf '%s\n' "$TASKS" | grep -Eq 'connectedBenchmarkAndroidTest'; then
  gradle :baselineprofile:connectedBenchmarkAndroidTest --no-daemon
else
  echo "No connected benchmark Android test task was created for :baselineprofile"
  exit 1
fi
