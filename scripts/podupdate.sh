#!/usr/bin/env bash
# podupdate: take a PodPlayer zip (e.g. downloaded from Claude), copy it into your git clone, commit and push.
# usage: podupdate ~/Downloads/PodPlayer-v0.9.zip "v0.9.0"
set -euo pipefail
ZIP="${1:?usage: podupdate <PodPlayer-vX.zip> [commit message]}"
MSG="${2:-Update from $(basename "$ZIP" .zip)}"
REPO="${PODREPO:-$HOME/dev/PodPlayer}"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
unzip -q "$ZIP" -d "$TMP"
SRC="$TMP/PodPlayer"
[ -d "$SRC" ] || SRC="$(find "$TMP" -mindepth 1 -maxdepth 1 -type d | head -1)"

cd "$REPO"
git pull --rebase --autostash
rsync -a --delete --exclude '.git/' "$SRC"/ ./
git add -A
if git diff --cached --quiet; then
  echo "Nothing changed."
  exit 0
fi
git commit -m "$MSG"
git push
echo "Pushed. Watch the build with: gh run watch"
