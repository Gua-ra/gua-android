#!/usr/bin/env bash
#
# Copyright 2026 Gua
# SPDX-License-Identifier: AGPL-3.0-only
#
# GUA FORK constraint guard.
#
# Fails the build if forbidden content has leaked into the tree or git history:
#   * application IDs or hostnames of a development environment
#   * AI authorship attribution in commit messages
#   * a committed keystore / signing secret (other than the known upstream debug & nightly keystores)
#
# check-private-identifiers.sh covers names that cannot be listed in a public repository.
#
# Runnable locally:  ./tools/scripts/check-constraints.sh
# Exit code 0 = clean, 1 = at least one violation found.
#
# Scope:
#   By default it scans the tracked working tree (git ls-files) plus the commit-message
#   history reachable from HEAD. Set GUA_CONSTRAINTS_BASE_REF=<ref> to only scan commit
#   messages in the range <ref>..HEAD (useful for PR CI to avoid re-scanning upstream history).

set -uo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

RED=$'\033[0;31m'
GREEN=$'\033[0;32m'
YELLOW=$'\033[0;33m'
RESET=$'\033[0m'

violations=0

fail() {
    echo "${RED}✗ CONSTRAINT VIOLATION:${RESET} $1"
    violations=$((violations + 1))
}

ok() {
    echo "${GREEN}✓${RESET} $1"
}

# ---------------------------------------------------------------------------
# 1. Application IDs and hostnames of a development environment in tracked file CONTENT.
# ---------------------------------------------------------------------------
# Usage: scan_tracked <description> <extended regular expression>
scan_tracked() {
    local matches status
    matches="$(git grep -I -n -E -e "$2")"
    status=$?
    if [ "$status" -eq 0 ]; then
        fail "$1 found in tracked files:"
        echo "$matches" | sed 's/^/    /'
    elif [ "$status" -eq 1 ]; then
        ok "no $1"
    else
        fail "the scan for $1 did not run"
    fi
}

echo "→ Scanning tracked file content for development identifiers..."
scan_tracked "development application ID" '(^|[^A-Za-z0-9_.-])[a-z]{2}\.[a-z0-9-]+\.gua([^A-Za-z0-9_-]|$)'
scan_tracked "development hostname" '(^|[^A-Za-z0-9_-])(dev|int|qa|staging|test)[0-9]*\.gua\.[a-z0-9-]+\.[a-z]{2,}'

# ---------------------------------------------------------------------------
# 2. AI authorship attribution in commit messages.
#
#    No "Co-Authored-By: Claude ..." trailers and no "Generated with ... AI"
#    style attributions are allowed in commit history.
# ---------------------------------------------------------------------------
echo "→ Scanning commit messages for AI attribution..."
if [ -n "${GUA_CONSTRAINTS_SKIP_HISTORY:-}" ]; then
    # Set when the caller has no meaningful range to scan (a new branch, a force push, a manual
    # run). Scanning the whole history instead would fail on commits that are already merged.
    LOG_RANGE=""
elif [ -n "${GUA_CONSTRAINTS_BASE_REF:-}" ]; then
    LOG_RANGE="${GUA_CONSTRAINTS_BASE_REF}..HEAD"
else
    LOG_RANGE="HEAD"
fi

if [ -z "$LOG_RANGE" ]; then
    echo "${YELLOW}-${RESET} commit-message scan skipped (no range to scan)"
else
    # --first-parent skips upstream's commits, which an upstream release merge brings in as its second parent.
    ai_attr="$(git log --first-parent "$LOG_RANGE" --format='%H%n%B' 2>/dev/null \
        | grep -i -E 'Co-Authored-By:[[:space:]]*Claude|Generated with .*(Claude|AI|Anthropic)|🤖 Generated with' || true)"
    if [ -n "$ai_attr" ]; then
        fail "AI authorship attribution found in commit messages (range: ${LOG_RANGE}):"
        echo "$ai_attr" | sed 's/^/    /'
    else
        ok "no AI attribution in commit messages (range: ${LOG_RANGE})"
    fi
fi

# ---------------------------------------------------------------------------
# 3. Committed keystore / signing secrets.
#
#    Any tracked keystore (*.keystore, *.jks, *.p12) or keystore.properties is a
#    violation, EXCEPT the two well-known upstream keystores that ship with the
#    base project:
#      - app/signature/debug.keystore   (the public Android debug key)
#      - app/signature/nightly.keystore (upstream nightly key; passwords come from env)
#    Real Gua release material is supplied via env / a gitignored keystore.properties.
# ---------------------------------------------------------------------------
echo "→ Scanning for committed keystores / signing secrets..."
ALLOWED_KEYSTORES=(
    "app/signature/debug.keystore"
    "app/signature/nightly.keystore"
)

is_allowed() {
    local f="$1"
    for allowed in "${ALLOWED_KEYSTORES[@]}"; do
        [ "$f" = "$allowed" ] && return 0
    done
    return 1
}

secret_hits=0
while IFS= read -r f; do
    [ -z "$f" ] && continue
    if is_allowed "$f"; then
        continue
    fi
    fail "committed signing secret / keystore: ${f}"
    secret_hits=$((secret_hits + 1))
done < <(git ls-files | grep -E '\.(keystore|jks|p12)$|keystore\.properties$' || true)

if [ "$secret_hits" -eq 0 ]; then
    ok "no unexpected committed keystores/secrets (only known upstream debug & nightly keystores present)"
fi

# ---------------------------------------------------------------------------
# Result
# ---------------------------------------------------------------------------
echo
if [ "$violations" -ne 0 ]; then
    echo "${RED}Constraint guard FAILED with ${violations} violation(s).${RESET}"
    exit 1
fi
echo "${GREEN}Constraint guard passed: tree is clean.${RESET}"
echo "${YELLOW}(scanned tracked files + commit messages in range ${LOG_RANGE})${RESET}"
exit 0
