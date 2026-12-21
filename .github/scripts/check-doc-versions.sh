#!/usr/bin/env bash
# Checks that the tool and library versions named in README.md, docs/CI-CD.md and
# docs/SECURITY-REVIEW.md match the build files, so the docs don't lag behind version bumps.
#
#   DOCS_WARN_ONLY=1   report mismatches as warnings (used on Dependabot PRs, which can't edit docs)
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

gradle=$(sed -n 's/.*gradle-\([0-9.]*\)-bin\.zip.*/\1/p' gradle/wrapper/gradle-wrapper.properties)
agp=$(sed -n 's/.*"com\.android\.application") version "\([^"]*\)".*/\1/p' build.gradle.kts)
kotlin=$(sed -n 's/.*"org\.jetbrains\.kotlin\.plugin\.compose") version "\([^"]*\)".*/\1/p' build.gradle.kts)
yubikit=$(sed -n 's/.*val yubikit = "\([^"]*\)".*/\1/p' app/build.gradle.kts)
ndk=$(sed -n 's/.*ndkVersion = "\([^"]*\)".*/\1/p' app/build.gradle.kts)
target=$(sed -n 's/.*targetSdk = \([0-9]*\).*/\1/p' app/build.gradle.kts)

echo "Build files: Gradle $gradle, AGP $agp, Kotlin $kotlin, YubiKit $yubikit, NDK $ndk, targetSdk $target"
level=error; [[ ${DOCS_WARN_ONLY:-} == 1 ]] && level=warning
bad=0

# check <name> <expected> <extended regex ending in the version> <files...>
check() {
  local name=$1 want=$2 re=$3; shift 3
  [[ -n $want ]] || { echo "::error::Couldn't read the $name version from the build files"; bad=1; return; }
  local hit file line got
  while IFS= read -r hit; do
    [[ -n $hit ]] || continue
    file=${hit%%:*}; hit=${hit#*:}; line=${hit%%:*}; hit=${hit#*:}
    got=$(grep -oE '[0-9]+(\.[0-9]+)*$' <<<"$hit")
    if [[ $got != "$want" ]]; then
      echo "::$level file=$file,line=$line::$file:$line says $name $got, but the build uses $want"
      bad=1
    fi
  done < <(grep -noE "$re" "$@" /dev/null || true)
}

docs=(README.md docs/CI-CD.md)
check Gradle    "$gradle"  'Gradle( wrapper)? [0-9]+(\.[0-9]+)+'                "${docs[@]}"
check AGP       "$agp"     '(AGP|Android Gradle plugin) [0-9]+(\.[0-9]+)+'      "${docs[@]}"
check Kotlin    "$kotlin"  '(built-in Kotlin, |Kotlin )[0-9]+(\.[0-9]+)+'       "${docs[@]}"
check YubiKit   "$yubikit" 'YubiKit [0-9]+\.[0-9]+\.[0-9]+'                     "${docs[@]}"
check YubiKit   "$yubikit" 'parsed by YubiKit [0-9]+(\.[0-9]+)+'                docs/SECURITY-REVIEW.md
check NDK       "$ndk"     'NDK [0-9]+(\.[0-9]+)+'                              "${docs[@]}"
check targetSdk "$target"  'targetSdk [0-9]+'                                   "${docs[@]}"

if (( bad )); then
  [[ $level == warning ]] && { echo "Docs are behind the build files (warning only)."; exit 0; }
  echo "Update the lines above (or the build files) so they agree."
  exit 1
fi
echo "Docs match the build files."
