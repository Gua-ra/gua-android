#!/usr/bin/env bash
#
# Copyright 2026 Gua
# SPDX-License-Identifier: AGPL-3.0-only
#
# Fails if a tracked file contains a private identifier from the GUA_FORBIDDEN_IDENTIFIERS environment variable
# (one per line, case-insensitive). CI sets the variable from the repository secret of the same name and skips the
# check in forks and for pull requests from forks and bots. Contributors do not need to run this script.
#
# CI logs are public: only the number of affected files is printed, because a path can contain the identifier.

set -uo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.." || exit 1

identifiers="$(printf '%s\n' "${GUA_FORBIDDEN_IDENTIFIERS:-}" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' | grep -v '^$')"
unset GUA_FORBIDDEN_IDENTIFIERS
if [ -z "$identifiers" ]; then
    echo "::error::GUA_FORBIDDEN_IDENTIFIERS is empty"
    exit 1
fi

# The process substitution keeps the identifiers out of the process list. Git's error output is discarded because it can
# contain a pattern.
contents="$(git grep -l -i -F -f <(printf '%s\n' "$identifiers") 2>/dev/null)"
status=$?
if [ "$status" -gt 1 ]; then
    echo "::error::The scan for private identifiers did not run"
    exit 1
fi
paths="$(git ls-files | grep -i -F -f <(printf '%s\n' "$identifiers"))"

files="$(printf '%s\n%s\n' "$contents" "$paths" | grep -v '^$' | sort -u | wc -l | tr -d ' ')"
if [ "$files" -ne 0 ]; then
    echo "::error::Private identifiers found in ${files} tracked file(s). Search for them in a local checkout."
    exit 1
fi
echo "No private identifiers in tracked files."
