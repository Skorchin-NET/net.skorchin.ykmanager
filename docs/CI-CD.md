# CI/CD for FobHelm

All pipelines run on GitHub Actions from `.github/workflows/`.

| Workflow | File | Trigger | Output |
|---|---|---|---|
| Android CI | `android-ci.yml` | push to `main`, pull requests, manual | debug APK, unit-test report (as workflow artifacts and a check) |
| Release build | `release.yml` | tag `v*`, manual | signed AAB + APK + SHA-256 sums attached to a GitHub Release; optional Play upload |
| Security scans | `security.yml` | push, PR, Mondays 12:30 UTC | OSV-Scanner SCA, Semgrep SAST, Android Lint report |
| Showcase site | `pages.yml` | changes under `site/`, manual, and started by `release.yml` after each release | [fobhelm.com](https://fobhelm.com) on GitHub Pages |
| Dependabot | `../dependabot.yml` | weekly | dependency and Actions update PRs (CI runs on each) |

## One-time setup: signing secrets

The release pipeline signs with the same upload keystore used locally (`keystore.jks`, alias `ykmanager`). Add these **repository secrets** under Settings → Secrets and variables → Actions:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 keystore.jks` |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | `ykmanager` |
| `KEY_PASSWORD` | key password |

With the GitHub CLI:

```bash
gh secret set KEYSTORE_BASE64   --body "$(base64 -w0 keystore.jks)"
gh secret set KEYSTORE_PASSWORD --body "<password>"
gh secret set KEY_ALIAS         --body ykmanager
gh secret set KEY_PASSWORD      --body "<password>"
```

`app/build.gradle.kts` reads `keystore.properties` locally and falls back to the `YK_KEYSTORE_FILE`, `YK_KEYSTORE_PASSWORD`, `YK_KEY_ALIAS`, `YK_KEY_PASSWORD` environment variables that the workflow exports. If neither exists the release variant is signed with the debug key; the release workflow fails a tagged build in that case (a manual dry run only warns).

## Release cadence: batch by area

Ship one release per area of work (for example "OTP slots over NFC" or "passkey provider"), not one per fix. Between releases, fixes land on `main` and are listed under `## Unreleased` at the top of `docs/RELEASE-NOTES.md`; every push to `main` still produces a debug APK artifact from **Android CI** for testing.

Cut the release when all of these hold:

- [ ] The fixes for the area are merged and listed under `## Unreleased`.
- [ ] Unit tests pass in CI, including tests for any parsing or decoding the fixes touched.
- [ ] The CI debug APK was tried on a physical YubiKey over each transport the changes affect (NFC tap, USB), using the steps from the bug report.
- [ ] No other area's work is half-finished on `main`; if it is, finish it or keep it behind its current behaviour.

A fix that only shows up on hardware after release goes into the next batch unless it causes data loss or locks users out; then ship it on its own as a patch release.

## One purpose per pull request

Each pull request does one thing, so its checks and hardware test cover exactly that change and a revert takes back only that change.

- **Dependency bumps stay on their own.** Don't push feature or fix commits onto a Dependabot branch (as happened with the YubiKit 3.4.0 bump, #96). Merge the bump, then open a new PR for the code change. If the new version needs code changes to build, those belong in the bump PR; add the `scope-ok` label.
- **Release PRs only bump the version and move the notes.** Fixes are merged in their own PRs first and listed under `## Unreleased` (as #93 did not: it bundled three fixes with v2.51).
- **One feature per PR.** A PR that adds several features (such as #89: YubiHSM Auth, PIV key types, CTAP 2.3 and SCP11b) is hard to hardware-test and to revert one piece of. Split it by feature.
- **Plugin bumps get tried before merging.** The Kotlin Compose plugin 2.5.0 bump was merged and reverted twice (#26/#27, #79/#90); Dependabot now ignores 2.5.0 (#94). For Gradle plugin bumps, wait for a green **Build & unit test** and try the CI debug APK before merging.

The **PR scope** workflow (`.github/workflows/pr-scope.yml`, script `.github/scripts/check-pr-scope.sh`) checks the first two rules and warns about PRs that add more than 600 lines of app source. It is advisory and not a required check. The `scope-ok` label turns its failures into a report.

## Test builds

Builds for trying a branch on a phone and a real key use the **hwtest** build type: the release build (same R8 shrinking and release signing), installed as a separate app.

| | Release | Test build |
|---|---|---|
| App name | FobHelm | FobHelm Test |
| Package | `net.skorchin.ykmanager` | `net.skorchin.ykmanager.test` |
| Version | `2.54` | `2.54-test` |
| Goes to Play | yes | never |

- **Make one:** Actions → **Test build** → Run workflow → pick the branch. The zipped APK is attached to the run and, by default, to a draft release `fobhelm-test-<branch>-<sha>`, which gives you a download link on the phone. Locally: `./gradlew :app:assembleHwtest`.
- **No versionCode bump.** It's a different app, so it installs next to the Play or GitHub copy at any versionCode. Don't bump `versionCode` for a test build; that's how 72–75 got used up before v2.51.
- **Separate app, separate state.** Settings, remembered OATH passwords and the passkey-provider switch are its own. Turn on "YubiKey (FobHelm Test)" separately under Passwords, passkeys & accounts.
- **Both apps answer a plugged-in key.** Android may ask which app to open. Untick Settings → USB → "Open FobHelm when a security key is plugged in" in whichever copy you aren't testing.
- **Testing the update path** (install over an existing copy with its data) still needs a release-type build with a higher versionCode. Do it once per release, not per test build.
- Draft test releases are deleted by the after-release job at the next tagged release.

## Cutting a release

1. Rename `## Unreleased` in `docs/RELEASE-NOTES.md` to `## vX.Y (versionCode N)` (it becomes the release body) and add a fresh, empty `## Unreleased` above it.
2. Bump `versionCode` (must increase on every Play upload) and `versionName` in `app/build.gradle.kts`.
3. Open a pull request with those two changes (for example "Release v2.28"). `main` is protected (see below), so it can only be merged once the required checks pass. Squash-merge it, then tag the merged commit and push the tag:

   ```bash
   git checkout main && git pull
   git tag v2.28
   git push origin v2.28
   ```

4. The **Release build** workflow verifies the tag equals `versionName`, builds, checks the signature and `applicationId`, and publishes a GitHub Release `v2.28` with:
   - `FobHelm-v2.28-playstore.aab` – upload this to Play Console
   - `FobHelm-v2.28-release.apk` – side-loadable APK
   - `FobHelm-v2.28-mapping.txt` – R8 mapping file, for reading obfuscated stack traces
   - `FobHelm-v2.28-native-debug-symbols.zip` – native libraries for Play Console (see below)
   - `FobHelm-v2.28-SHA256SUMS.txt`

   Tags containing a hyphen (e.g. `v2.28-rc1`) are published as pre-releases.

A manual run (Actions → Release build → Run workflow) from any branch builds the same artifacts without creating a release unless *publish_release* is ticked.

## Release builds: R8 and debug symbols

- **R8** shrinks and obfuscates the release build (`isMinifyEnabled = true`, `isShrinkResources = true`, rules in `app/proguard-rules.pro`). The mapping file is inside the App Bundle, so Play Console de-obfuscates crash and ANR reports by itself; the release also carries it as `FobHelm-vX.Y-mapping.txt` for reports from side-loaded APKs. After changing reflection-based code (serialisation, Credential Manager callbacks), check a release build on a phone, not only the debug build.
- **NDK** `ndkVersion = "29.0.14206865"` is pinned in `app/build.gradle.kts` because `ndk { debugSymbolLevel = "SYMBOL_TABLE" }` needs it to extract symbols. CI runners install it on demand; locally, install it with `sdkmanager "ndk;29.0.14206865"`.
- **Native debug symbols**: the only native code is a prebuilt, already-stripped AndroidX library, so AGP has no symbols to put in the bundle and Play Console warns about missing symbols. `release.yml` therefore zips the bundle's `.so` files as `FobHelm-vX.Y-native-debug-symbols.zip`; upload it in Play Console → App bundle explorer → Downloads → Native debug symbols.

## After a release

The **after-release** job in `release.yml` runs for tagged releases (not pre-releases):

- It starts `pages.yml`, which stamps the latest published release's version and date into `site/index.html` (`.github/scripts/stamp-site-version.sh`) before deploying, so fobhelm.com shows the new version without a manual site PR. The committed `site/index.html` may show an older version; the deployed page is always current.
- It deletes draft releases whose tag starts with `fobhelm-test-` (test builds made for hardware checks). Published releases are never touched.

## Branch protection on `main`

`main` only changes through pull requests. Branch protection requires:

- a pull request for every change; no direct pushes, also for admins
- passing checks: **Build & unit test**, **lint**, **semgrep** and **sca / osv-scan**
- linear history (use squash or rebase merges); no force pushes or branch deletion

No review approval is required, so a solo maintainer can merge their own pull request once the checks are green. Branches don't need to be up to date with `main` before merging. Tags are not affected, so pushing a release tag still triggers the **Release build** workflow.

**Every change reaches `main` through a merged pull request, including after a GitHub error.** If a merge fails (a server error, a conflict, or a PR that was closed by mistake), don't push the branch to `main` and don't rebase it in by hand. Rebase the branch on `main`, open a new pull request from it that links the failed one, wait for the required checks, and merge that. That way every commit on `main` has had the checks run on it and has a PR to point back to.

## Optional: automatic Google Play upload

1. In Play Console create a service account with *Release manager* access to the app and download its JSON key.
2. Add the secret `PLAY_SERVICE_ACCOUNT_JSON` (full JSON) — ideally in an environment named `google-play` so you can require manual approval.
3. Either set the repository **variable** `PLAY_TRACK` (`internal`, `alpha`, `beta` or `production`) to upload on every tag, or pick the track in the manual run form.

Uploads are created in **draft** status so nothing goes live without a review in Play Console. The first upload of a brand-new app still has to be done by hand in Play Console; after that the API works.

## Build environment

- `ubuntu-latest` runner with Temurin JDK 17 and the pre-installed Android SDK (AGP downloads platform 37 / build-tools on demand).
- The Gradle wrapper is validated by `gradle/actions/setup-gradle` (`validate-wrappers: true`); build cache is written only from `main`.
- The release runtime classpath is locked (`app/gradle.lockfile`), so CI builds exactly what was scanned. Refresh it after changing app dependencies with `./gradlew :app:dependencies --configuration releaseRuntimeClasspath --write-locks`.
- Gradle wrapper 9.9.4 with Android Gradle plugin 9.5.3 and YubiKit 3.4.0; compileSdk 37.1 (`release(37) { minorApiLevel = 1 }`), targetSdk 36.
- The **Docs versions** workflow (`.github/scripts/check-doc-versions.sh`) fails when README.md, this file or SECURITY-REVIEW.md name a different Gradle, AGP, Kotlin, YubiKit, NDK or targetSdk version than the build files. On Dependabot PRs it only warns, since Dependabot can't edit the docs; update the docs in a follow-up PR.
- **Actions are pinned to commit SHAs**, with the version in a trailing comment (for example `actions/checkout@3d3c42e… # v7.0.1`), so a moved or compromised tag can't change what runs. Dependabot updates the SHA and the comment together; when adding a step by hand, look up the release's commit (`gh api repos/OWNER/REPO/commits/TAG --jq .sha`) and use the same format. Current versions: `actions/checkout` v7, `actions/setup-java` v6, `gradle/actions/setup-gradle` v6, `actions/upload-artifact` v7, `actions/download-artifact` v8, `actions/configure-pages` v6, `actions/upload-pages-artifact` v5, `actions/deploy-pages` v5.
- Build-tool dependencies: GitHub's dependency graph also lists libraries the Android Gradle plugin pulls in (reported against `settings.gradle.kts`). Dependabot can't update those, so the root `build.gradle.kts` raises vulnerable ones to patched versions with `buildscript` constraints; check them with `./gradlew buildEnvironment`.
