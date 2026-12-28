#!/usr/bin/env bash
# Runs a command (a build) with a keyring of its own for LinuxSecretServiceTest, which it turns on (KAID_SECRET_SERVICE_TESTS=1): a session bus of
# its own (dbus-run-session) and a gnome-keyring-daemon on it, whose runtime and data folders are temporary, so that the test never reaches the
# user's bus nor keyring. The daemon is stopped by its process id, never by its name (the user's own runs beside it).
# Usage: scripts/with-test-keyring.sh <command> [arguments…]     (needs dbus, gnome-keyring and gdbus)
set -euo pipefail

if [[ "${1:-}" != "--inside" ]]; then
  work="$(mktemp -d "${TMPDIR:-/tmp}/kaid-keyring.XXXXXX")"
  trap 'rm -rf "$work"' EXIT
  mkdir -m 700 "$work/run" "$work/data"
  # A runtime folder of its own: gnome-keyring-daemon would otherwise find the user's control socket in theirs and talk to their daemon.
  XDG_RUNTIME_DIR="$work/run" XDG_DATA_HOME="$work/data" dbus-run-session -- "$0" --inside "$@"
  exit $?
fi
shift

printf '' | gnome-keyring-daemon --foreground --unlock --components=secrets --control-directory="$XDG_RUNTIME_DIR/keyring" > "$XDG_RUNTIME_DIR/daemon.log" 2>&1 &
daemon=$!
trap 'kill "$daemon" 2>/dev/null || true' EXIT
if ! timeout 10 gdbus wait --session org.freedesktop.secrets; then
  echo "The keyring of the test did not start:" >&2
  cat "$XDG_RUNTIME_DIR/daemon.log" >&2
  exit 1
fi
KAID_SECRET_SERVICE_TESTS=1 "$@"
