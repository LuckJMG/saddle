#!/usr/bin/env bash
# Usage: release-notes.sh <tag>
# Prints Markdown release notes from the Conventional Commits between the previous tag and <tag>.
# Set GITHUB_REPOSITORY (owner/name) for the compare link. If it is not set, the script reads the origin remote.
set -euo pipefail

tag="${1:?usage: release-notes.sh <tag>}"
if [[ "$tag" == -* ]]; then
  printf 'invalid tag: %s\n' "$tag" >&2
  exit 1
fi
if ! git rev-parse --verify --quiet "refs/tags/${tag}" >/dev/null; then
  printf 'tag not found: %s\n' "$tag" >&2
  exit 1
fi
previous="$(git describe --tags --abbrev=0 "refs/tags/${tag}^" 2>/dev/null || true)"
range="${previous:+${previous}..}${tag}"

repo="${GITHUB_REPOSITORY:-$(git remote get-url origin | sed -E 's#^(git@[^:]+:|https://[^/]+/)##; s#\.git$##')}"
server="${GITHUB_SERVER_URL:-https://github.com}"

breaking="" features="" fixes="" other=""
conventional_re='^([a-z]+)(\([^)]*\))?(!?): (.*)$'
# Each record is "hash<US>subject<US>body<RS>", because a body can hold newlines.
while IFS=$'\x1f' read -r -d $'\x1e' hash subject body; do
  hash="${hash#$'\n'}"
  type=""
  bang=""
  description="$subject"
  if [[ "$subject" =~ $conventional_re ]]; then
    type="${BASH_REMATCH[1]}"
    bang="${BASH_REMATCH[3]}"
    description="${BASH_REMATCH[4]}"
  fi
  entry="- ${description} (${hash})"$'\n'
  if [[ -n "$bang" ]] || [[ "$body" == *"BREAKING CHANGE"* ]]; then
    breaking+="$entry"
  elif [[ "$type" == "feat" ]]; then
    features+="$entry"
  elif [[ "$type" == "fix" ]]; then
    fixes+="$entry"
  else
    other+="$entry"
  fi
done < <(git log --format='%h%x1f%s%x1f%b%x1e' "$range" --)

section() {
  if [[ -n "$2" ]]; then
    printf '## %s\n\n%s\n' "$1" "$2"
  fi
}

section "Breaking changes" "$breaking"
section "Features" "$features"
section "Fixes" "$fixes"
section "Other changes" "$other"

if [[ -n "$previous" ]]; then
  printf '**Full Changelog**: %s/%s/compare/%s...%s\n' "$server" "$repo" "$previous" "$tag"
else
  printf '**Full Changelog**: %s/%s/commits/%s\n' "$server" "$repo" "$tag"
fi
