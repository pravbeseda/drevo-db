#!/bin/bash

# Puts the newest published main database into DB/ unless it is already there: a full build may have run elsewhere.
# Run from the repository root (make.sh does it before a patch build).

set -eo pipefail

MAINS=$(gh api "repos/{owner}/{repo}/releases" --paginate \
    --jq '.[] | select(.draft | not) | .tag_name as $tag | .assets[].name | select(startswith("main.")) | "\(.) \($tag)"')
if [ -z "$MAINS" ]; then
    echo "Error: no release holds a main database" >&2
    exit 1
fi
read -r MAIN_FILE RELEASE < <(sort -t. -k2,2n <<< "$MAINS" | tail -1)

if [ -f "DB/$MAIN_FILE" ]; then
    exit 0
fi

echo "Downloading $MAIN_FILE from $RELEASE..."
WORK_DIR=$(mktemp -d "$PWD/DB/fetch-main.XXXXXX")
trap 'rm -rf "$WORK_DIR"' EXIT
gh release download "$RELEASE" --dir "$WORK_DIR" --pattern "$MAIN_FILE" --pattern SHA256SUMS
(cd "$WORK_DIR" && grep "  $MAIN_FILE\$" SHA256SUMS | shasum -a 256 --check)
mv "$WORK_DIR/$MAIN_FILE" DB/
