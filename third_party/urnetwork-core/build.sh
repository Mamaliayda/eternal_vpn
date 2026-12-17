#!/usr/bin/env bash
# Builds the pinned URnetwork Android core. Run from any directory: bash build.sh [output].
set -euo pipefail
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
if [[ $# -gt 1 ]]; then
  echo "Usage: bash $0 [output-path]" >&2
  exit 2
fi
if [[ $# -eq 1 ]]; then
  exec python3 "$REPO_ROOT/scripts/build-urnetwork.py" --output "$1"
fi
exec python3 "$REPO_ROOT/scripts/build-urnetwork.py"
