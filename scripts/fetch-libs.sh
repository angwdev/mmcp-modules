#!/usr/bin/env bash
# Copy the plugin jars the modules compile against (no usable Maven artifact, not redistributable) into ./libs
# (git-ignored, never committed). Compile-only.
#   scripts/fetch-libs.sh <plugins-folder>       a local folder, or host:path for rsync over SSH
# With an MMCP clone beside this one that has scripts/dev-env.local.sh, the default is its dev server's `full`
# instance.
set -euo pipefail
cd "$(dirname "$0")/.."
SRC="${1:-}"
if [ -z "$SRC" ]; then
  for d in ../mmcp ../MMCP; do
    if [ -f "$d/scripts/dev-env.local.sh" ]; then
      # shellcheck disable=SC1091
      source "$d/scripts/dev-env.sh"
      SRC="$DEV_HOST:$DEV_ROOT/full/plugins"
      break
    fi
  done
fi
[ -n "$SRC" ] || { echo "usage: scripts/fetch-libs.sh <server plugins folder | host:path>" >&2; exit 2; }
mkdir -p libs
rsync -rtq --exclude='MMCP.jar' --exclude='mmcp-*.jar' --include='*.jar' --exclude='*' "$SRC/" libs/
ls libs | sed 's/^/  /'
