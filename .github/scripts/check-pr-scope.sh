#!/usr/bin/env bash
# Keeps pull requests single-purpose (docs/CI-CD.md, "One purpose per pull request").
#
#   BASE        base commit (the PR's merge base with main)
#   HEAD        head commit of the PR
#   HEAD_REF    PR branch name (dependabot/... for Dependabot)
#   LABELS      comma-separated PR labels; "scope-ok" skips the failing rules
#
# Fails when
#   1. a Dependabot PR changes app or site source (feature work rides on a dependency bump), or
#   2. a release PR (one that changes versionCode) also changes app source (fixes bundled
#      with the version bump).
# Warns (doesn't fail) when one PR adds more than SPLIT_WARN_LINES lines of app source.
set -euo pipefail

BASE=${BASE:?}; HEAD=${HEAD:?}; HEAD_REF=${HEAD_REF:-}; LABELS=${LABELS:-}
SPLIT_WARN_LINES=${SPLIT_WARN_LINES:-600}

files=$(git diff --name-only "$BASE" "$HEAD")
src=$(grep -E '^app/src/(main|test)/|^site/' <<<"$files" || true)
main_src=$(grep -E '^app/src/main/' <<<"$files" || true)
fail=0

note() { echo "::$1 title=PR scope::$2"; echo "- $2" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"; }

override=false
[[ ",$LABELS," == *",scope-ok,"* ]] && override=true

# 1. Dependency PRs change dependency files only.
if [[ $HEAD_REF == dependabot/* && -n $src ]]; then
  note error "Dependabot PR also changes app or site source: $(tr '\n' ' ' <<<"$src"). Keep the dependency bump on its own and open a separate PR for the code change. If the bump needs the code change to build, add the scope-ok label."
  fail=1
fi

# 2. Release PRs only bump the version and move the notes.
if git diff "$BASE" "$HEAD" -- app/build.gradle.kts | grep -qE '^[+-][[:space:]]*versionCode[[:space:]]*='; then
  if [[ -n $main_src ]]; then
    note error "This PR changes versionCode (a release PR) and also app source: $(tr '\n' ' ' <<<"$main_src"). Merge the fixes in their own PR first, then cut the release (docs/CI-CD.md, \"Cutting a release\")."
    fail=1
  fi
fi

# 3. Very large feature PRs are hard to hardware-test as one unit.
if [[ -n $main_src ]]; then
  added=$(git diff --numstat "$BASE" "$HEAD" -- app/src/main | awk '{ s += $1 } END { print s + 0 }')
  if (( added > SPLIT_WARN_LINES )); then
    note warning "This PR adds $added lines of app source. Consider one PR per feature so each can be tried on a key on its own."
  fi
fi

if (( fail )); then
  if $override; then
    echo "scope-ok label set: reporting only."
    exit 0
  fi
  exit 1
fi
echo "PR scope OK."
