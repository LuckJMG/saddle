#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
release_notes="${script_dir}/release-notes.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

export GITHUB_REPOSITORY="example/saddle"
export GITHUB_SERVER_URL="https://github.com"

git -C "$tmp" init -q
git -C "$tmp" config user.name "Test"
git -C "$tmp" config user.email "test@example.com"

commit() {
  local subject="$1"
  local body="${2:-}"
  if [[ -n "$body" ]]; then
    git -C "$tmp" commit --allow-empty -q -m "$subject" -m "$body"
  else
    git -C "$tmp" commit --allow-empty -q -m "$subject"
  fi
}

assert_contains() {
  local haystack="$1"
  local needle="$2"
  local label="$3"
  if [[ "$haystack" != *"$needle"* ]]; then
    printf 'FAIL (%s): expected to find %q\nOutput:\n%s\n' "$label" "$needle" "$haystack" >&2
    exit 1
  fi
}

assert_not_contains() {
  local haystack="$1"
  local needle="$2"
  local label="$3"
  if [[ "$haystack" == *"$needle"* ]]; then
    printf 'FAIL (%s): did not expect to find %q\nOutput:\n%s\n' "$label" "$needle" "$haystack" >&2
    exit 1
  fi
}

# First release (single-tag output)
commit "feat: initial feature"
commit "fix(cli): scoped fix"
commit "fix typo"
git -C "$tmp" tag v0.1.0

out_v1="$(cd "$tmp" && "$release_notes" v0.1.0)"
assert_contains "$out_v1" $'## Features\n\n- initial feature (' "v0.1.0 features"
assert_contains "$out_v1" $'## Fixes\n\n- scoped fix (' "v0.1.0 fixes"
assert_contains "$out_v1" $'## Other changes\n\n- fix typo (' "v0.1.0 non-conventional in other"
assert_contains "$out_v1" "**Full Changelog**: https://github.com/example/saddle/commits/v0.1.0" "v0.1.0 single-tag link"

# Second release (range output + breaking changes)
commit "feat(core): scoped feature"
commit "fix: unscoped fix"
commit "feat!: breaking via bang"
commit "refactor(api): body breaking" "BREAKING CHANGE: removed old flag"
commit "chore: housekeeping"
git -C "$tmp" tag v0.2.0

out_v2="$(cd "$tmp" && "$release_notes" v0.2.0)"
assert_contains "$out_v2" "## Breaking changes" "v0.2.0 breaking section"
assert_contains "$out_v2" "- breaking via bang (" "v0.2.0 bang breaking"
assert_contains "$out_v2" "- body breaking (" "v0.2.0 body breaking"
assert_contains "$out_v2" $'## Features\n\n- scoped feature (' "v0.2.0 scoped feature"
assert_contains "$out_v2" $'## Fixes\n\n- unscoped fix (' "v0.2.0 unscoped fix"
assert_contains "$out_v2" $'## Other changes\n\n- housekeeping (' "v0.2.0 other"
assert_not_contains "$out_v2" "initial feature" "v0.2.0 excludes v0.1.0 commits"
assert_contains "$out_v2" "**Full Changelog**: https://github.com/example/saddle/compare/v0.1.0...v0.2.0" "v0.2.0 range link"

printf 'PASS: release-notes.sh\n'
