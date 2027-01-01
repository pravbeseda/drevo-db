#!/bin/bash

# Tells build-database.yml whether to build: build=true or build=false on stdout, the reason on stderr.
# Usage: ./build-due.sh <GitHub event name>
# A scheduled run builds once a month. On the 1st it leaves a missing export to the next run; after that, and in a
# run started by hand, a missing export is an error.

set -eo pipefail

EVENT=$1

if [ "$EVENT" = schedule ]; then
    # `gh release create` leaves a draft behind when it is interrupted.
    TAGS=$(gh release list --exclude-drafts --json tagName --jq '.[].tagName')
    if RELEASE=$(grep -m1 -- "-$(date -u +%y%m)[0-9][0-9]$" <<< "$TAGS"); then
        echo "::notice::Nothing to build: $RELEASE is this month's release." >&2
        echo "build=false"
        exit 0
    fi
fi

MONTH=$(LC_ALL=C date -u "+%b %Y")
MODIFIED=$(curl -fsSI https://drevo-info.ru/drevo2.tar.gz | tr -d '\r' | grep -i "^last-modified:" || true)
if [[ "$MODIFIED" == *" $MONTH "* ]]; then
    echo "build=true"
    exit 0
fi

REASON="The site has no export of $MONTH yet (${MODIFIED:-no answer})."
if [ "$EVENT" = schedule ] && [ "$(date -u +%d)" = 01 ]; then
    echo "::notice::$REASON The next scheduled run tries again." >&2
    echo "build=false"
    exit 0
fi
echo "::error::$REASON" >&2
exit 1
