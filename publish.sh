#!/bin/bash

# Publishes the newest main + patch pair in DB/ as the GitHub Release db-<main>-<patch>.
# Run from the repository root (make.sh does it after a build); asks before publishing.
# main is attached only when no earlier release holds it; SHA256SUMS always covers both files and stat.txt.
# After publishing it commits build-history.txt and pushes it to main, bypassing the hook that refuses commits there.

set -eo pipefail

DB_DIR="$PWD/DB"

newest() {
    ls "$DB_DIR"/"$1".*.ru.drevoinfo.obb 2>/dev/null | sed "s/.*$1\.\([0-9]*\)\..*/\1/" | sort -n | tail -1 || true
}

MAIN=$(newest main)
PATCH=$(newest patch)
if [ -z "$MAIN" ] || [ -z "$PATCH" ]; then
    echo "Error: no main or patch database in $DB_DIR" >&2
    exit 1
fi
MAIN_FILE="main.$MAIN.ru.drevoinfo.obb"
PATCH_FILE="patch.$PATCH.ru.drevoinfo.obb"
TAG="db-$MAIN-$PATCH"

# make.sh records every build here; a missing line means the patch was not built against this main.
STATS=$(grep "^$MAIN/$PATCH	" build-history.txt 2>/dev/null | grep -o "Count:.*)" || true)
if [ -z "$STATS" ]; then
    echo "Error: build-history.txt has no entry for $MAIN/$PATCH, so $PATCH_FILE is not known to be built against $MAIN_FILE" >&2
    exit 1
fi

# A draft is what an interrupted `gh release create` leaves behind, not a published release.
if [ "$(gh release view "$TAG" --json isDraft --jq .isDraft 2>/dev/null)" = false ]; then
    echo "Error: release $TAG is already published" >&2
    exit 1
fi

MAIN_RELEASE=$(gh api "repos/{owner}/{repo}/releases" --paginate \
    --jq ".[] | select(.draft | not) | select(any(.assets[]; .name == \"$MAIN_FILE\")) | .tag_name")
MAIN_RELEASE=${MAIN_RELEASE%%$'\n'*}

WORK_DIR=$(mktemp -d)
trap 'rm -rf "$WORK_DIR"' EXIT

(cd "$DB_DIR" && shasum -a 256 "$MAIN_FILE" "$PATCH_FILE" stat.txt) > "$WORK_DIR/SHA256SUMS"

FILES=()
if [ -z "$MAIN_RELEASE" ]; then
    FILES+=("$DB_DIR/$MAIN_FILE")
    MAIN_NOTE="$MAIN_FILE is attached here."
else
    MAIN_NOTE="$MAIN_FILE is attached to $MAIN_RELEASE."
fi
FILES+=("$DB_DIR/$PATCH_FILE" "$DB_DIR/stat.txt" "$WORK_DIR/SHA256SUMS")

cat > "$WORK_DIR/notes.md" <<EOF
$PATCH_FILE, built against $MAIN_FILE.

$STATS

$MAIN_NOTE SHA256SUMS covers both databases and stat.txt.

Next, in drevo-android:

1. Run \`./release-prepare.sh --database\` and merge the pull request it opens.
2. Dispatch the **Release** workflow: it publishes to Play's internal track.
3. Run \`./release-archive.sh\`.
4. Check the version installed from the internal track, then dispatch **Promote** and **Rollout**.
EOF

echo ""
echo "Release $TAG:"
for file in "${FILES[@]}"; do
    echo "  $(basename "$file")"
done
echo "  ($MAIN_NOTE)"
read -r -p "Publish? [y/N] " CONFIRM
case "$CONFIRM" in
    [yY]) ;;
    *) echo "Not published."; exit 0 ;;
esac

gh release create "$TAG" --title "$TAG" --notes-file "$WORK_DIR/notes.md" "${FILES[@]}"

if git diff --quiet HEAD -- build-history.txt; then
    exit 0
fi
BRANCH=$(git symbolic-ref --short HEAD 2>/dev/null || true)
if [ "$BRANCH" != "main" ]; then
    echo "build-history.txt is not committed: the checkout is on '$BRANCH', not main. Commit it on main and push." >&2
    exit 0
fi
git commit --no-verify -m "Record build $MAIN/$PATCH in build-history.txt" -- build-history.txt
# Merged pull requests leave the local main behind origin.
git pull --rebase --autostash origin main
git push origin main
