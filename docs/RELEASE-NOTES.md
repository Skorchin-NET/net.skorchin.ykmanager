# Release notes

Each `## vX.Y` section is copied into the GitHub Release body by `.github/workflows/release.yml`. Changes merged since the last release collect under `## Unreleased` until the next batched release (see [CI-CD.md](CI-CD.md#release-cadence-batch-by-area)).

## Unreleased

## v2.55 (versionCode 81)

- FIDO: keys that don't report a maximum PIN length no longer show "Max PIN length 63". YubiKit fills in the CTAP default when the key sends nothing, so every key showed the row.
- Encrypt NFC traffic (SCP11b): keys that don't report a serial number no longer reuse another key's encryption details, which made the second key fail to connect. The SCP11b setup moved into its own tested helper.
- Test builds now install as a separate app, "FobHelm Test", next to FobHelm instead of replacing it. Android's passkey provider list names it "YubiKey (FobHelm Test)".

## v2.54 (versionCode 80)

- Home: new Key security card shows the Yubico security advisories that apply to the connected key's firmware, such as EUCLEAK (YSA-2024-03) on YubiKey 5 keys before 5.7. Each one shows Yubico's severity, what an attacker would need, when it matters, what you can do, and a link to Yubico's advisory. Mark one as reviewed to fold it away for that key. The list ships with the app and is checked without going online. Firmware can't be updated, so the card explains rather than alarms.

## v2.53 (versionCode 78)

- Authenticator: adding an account over NFC no longer fails with "Permission Denial: Tag … is out of date". On some phones (seen on a Galaxy S26 Ultra with Android 17) the tap reached FobHelm through Android instead of FobHelm's own NFC reader, and the key was read a second time while the app resumed, so the first read could no longer be used. FobHelm now waits briefly for that fresh read, and if a read is still out of date it retries on the newer tap or asks you to tap again.

## v2.52 (versionCode 77)

- Passkeys: saving a Meta passkey (Facebook, Instagram, Messenger) to a YubiKey now works. Instagram refused new passkeys that listed the "smart-card" connection YubiKey firmware 5.8 reports; FobHelm now lists only USB and NFC.
- Passkeys: sites that save passkeys under a related domain now work in browsers, such as Meta, which uses accounts.meta.com from facebook.com and instagram.com. FobHelm checks the site's published list of related addresses (/.well-known/webauthn), as browsers do, and refuses addresses that aren't on it.
- Passkeys: when saving or using a passkey fails, the passkey log and Settings > Diagnostics now record the exact error from the key or YubiKit (no PINs or keys), and note when a response was handed back but the app or site still refused it.
- Passkeys: the passkey log no longer shows PRF (hmac-secret) or large blob outputs, only their size.
- Updated YubiKit to 3.4.0.

## v2.51 (versionCode 76)

- Authenticator: fixed a crash when tapping Scan QR code. The release build was stripping parts of Google's code scanner that it needs at runtime. If Google's scanner still can't start, FobHelm now opens its built-in scanner instead of closing.
- Authenticator: a code generated with a touch now stays on screen until it expires. Before, the accounts list reloaded straight after the touch and locked the card again.
- Authenticator: deleting an account that requires touch now asks you to touch the key first, like Yubico Authenticator. No touch means nothing is deleted. Thanks to u/gluetheknot on r/yubikey for the report.
- Authenticator: accounts that require touch now say so on their card, and a new Details item in each account's menu shows its type and whether touch is required. Add and import explain what Require touch does and that it can only be set when an account is added.
- Settings > Diagnostics: a log of QR scanning and USB/NFC steps, plus details of any crash, to copy or share. It never includes PINs, passwords, secrets, codes or scanned QR contents. After a crash, FobHelm points you to it on the next launch.

YubiKey 5.8 and YubiKit 3.3 features (not yet tested on a key):

- New YubiHSM Auth screen (under Advanced): list, add, generate, import and delete the credentials used to log in to a YubiHSM 2, save an EC credential's public key, change a credential's password (firmware 5.8+) and change the management key. YubiHSM Auth also appears in the Key report and under Factory reset.
- Smart card: generate Ed25519 and X25519 keys (firmware 5.7+), and ML-DSA / ML-KEM keys on keys that offer them. X25519 and ML-KEM keys can't sign, so FobHelm saves their public key instead of a certificate. Triple DES management keys are no longer offered on keys that dropped them.
- Passkeys: shows the new CTAP 2.3 details on firmware 5.8+. You can choose to list passkeys without the PIN next time; the key gives FobHelm a read-only token that can't sign in, delete or change anything (the PIN itself is never stored). Enterprise Edition keys can turn on enterprise attestation, and the passkey sheet uses it when an allowed website asks.
- Passkey sheet: explicit support for payment confirmation (thirdPartyPayment) and signing (previewSign) requests, next to the existing PRF, large blob and credential protection support.
- Settings > NFC security: new opt-in "Encrypt NFC traffic (SCP11b)" for firmware 5.7.2+.

## v2.50 (versionCode 71)

- Back button: on Home, Back now leaves FobHelm straight away, without the "Exit FobHelm?" prompt. Back still closes the menu first and returns to Home from other screens.

## v2.49 (versionCode 70)

- Internal: the USB and NFC code in `YubiKeyCore` is split into smaller parts with unit tests that don't need a key: USB-first routing, the lock-screen USB drop note, rescanning when the app comes to the front, key-switch detection and forgetting the FIDO PIN when another key is connected. No change in behaviour.

## v2.48 (versionCode 69)

- The FobHelm logo now appears inside the app: in the menu header, on Home before a key is read, on About & legal, and on the first-run Terms of Use. The Android 12+ launch screen now shows the icon on black, so the silver logo is visible.
- About & legal: if you installed FobHelm from GitHub instead of Google Play, a card now invites you to join the testers group and the Play closed test, so FobHelm can reach the 12 testers Google requires before going public. Copies installed from Google Play don't show it.
- Smaller download: the release build is now optimized with R8 (the APK shrinks from about 19.5 MB to about 5.6 MB). Crash reports in Google Play Console are now readable, because each bundle includes its deobfuscation map and the release ships a native debug symbols file.
- Safer passkey requests: FobHelm now refuses a passkey request from an app (not a browser) whose website name is not a plain domain (for example `site.com@other.com`) before checking anything online. Requests from browsers are unchanged.
- Build safety: every GitHub Actions step in the build, release and security workflows is pinned to an exact commit, so a hijacked tag can't change how FobHelm is built or signed. Dependabot keeps the pins up to date.

## v2.47 (versionCode 65)

- Back button: pressing Back on any screen now returns to Home instead of closing the app. On Home, Back asks "Exit FobHelm?" before leaving. If the menu is open, Back closes it first.
- Library and build updates: Jetpack Compose (BOM 2026.12.00), Guava 33.8.0, jose4j 0.9.7, Commons Lang 3.22.0, Android Gradle Plugin 9.5.3 and Gradle 9.9.3. The app now compiles against Android API 37.1; supported Android versions are unchanged.

## v2.46 (versionCode 63)

- NFC taps stay in FobHelm: while the app is open, every tap now comes to FobHelm, even at moments when Android drops the app's NFC reader mode. Before, a tap could open the my.yubico.com link in the browser or another NFC app (such as Samsung Secure Folder) unless you pressed Read key first. Settings > USB status now also lists NFC events to help diagnose taps.
- Help & troubleshooting explains what to do when a tap opens Samsung Secure Folder: an NFC app installed inside Secure Folder takes the tap away from FobHelm.
- New FobHelm logo: a new launcher icon (silver emblem with a green ring on black), including a themed monochrome icon for Android 13 and later.
- YK Manager is now FobHelm. The app name, passkey provider label, menus and messages use the new name. It is the same app (package `net.skorchin.ykmanager`), so it updates in place and keeps your settings, remembered accounts and passkey provider setup. If Android lists the provider under the old name, switch it off and on in Settings > Passwords, passkeys & accounts.
- Plainer wording: buttons and messages now say "key" or "security key" instead of "YubiKey" for everyday actions (for example "Read key", "Touch your key", "Use security key" in the passkey sheet). Model names, compatibility notes and the trademark notice still say YubiKey.

## v2.45 (versionCode 62)

- Easier to find your way: the menu groups everyday screens (Authenticator codes, Passkeys, Fingerprints) above an Advanced section (Smart card, OpenPGP, OTP slots, Interfaces, Batch setup, Key report), with a one-line explanation under each. Screens the connected key doesn't support stay listed, greyed out with the reason.
- A status line under the title always shows which YubiKey is connected (name and serial), over USB or NFC, and whether it is ready. Switching keys shows "Switched to …".
- The NFC prompt is now a bottom sheet that says why a tap is needed, where to hold the key, and offers "Try USB again" when a key is plugged in.
- PIN, PUK and password tries are shown as "N of M tries left" with a bar, turn red at three or fewer with what happens at zero, and the passkey PIN dialog warns before the last tries.
- New Help & troubleshooting page with the live USB status, the phone settings that block YubiKeys (Auto Blocker, Block USB connections while locked, Advanced Protection) and NFC tips; Settings keeps only preferences.
- USB status now records each attempt to read the key (smart card, OTP, FIDO, management) with its timing and any error, the key's USB interfaces, and the firmware of the last key read.

- Passkeys: the FIDO2 PIN you type is kept in memory only for the YubiKey it was entered on (it is never stored). Swapping to a different key, including unplugging one and plugging in another, now forgets it, so it is never tried on the wrong key, where each wrong try costs one of the key's 8 PIN retries.

### Screenshots

YK Manager v2.45 with a YubiKey 5C NFC connected over USB. Account emails, one-time codes and the key's serial number are placeholders.

<table>
  <tr>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/home.webp" width="160" alt="Home screen with a YubiKey 5C NFC connected over USB"><br>Home</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/menu.webp" width="160" alt="Menu with everyday screens above the Advanced section"><br>Menu</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/accounts.webp" width="160" alt="Authenticator codes"><br>Authenticator codes</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/passkeys.webp" width="160" alt="Passkey provider settings"><br>Passkeys</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/fido2.webp" width="160" alt="FIDO2 PIN and security settings"><br>FIDO2</td>
  </tr>
  <tr>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/smart-card.webp" width="160" alt="Smart card PIV application with tries left"><br>Smart card</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/openpgp.webp" width="160" alt="OpenPGP PINs"><br>OpenPGP</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/openpgp-keys.webp" width="160" alt="OpenPGP keys"><br>OpenPGP keys</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/otp-slots.webp" width="160" alt="OTP slots and decoder"><br>OTP slots</td>
    <td align="center"><img src="https://raw.githubusercontent.com/Skorchin-NET/net.skorchin.ykmanager/main/docs/screenshots/v2.45/otp-configure.webp" width="160" alt="Configure slot 2 dialog"><br>Configure a slot</td>
  </tr>
</table>

## v2.44 (versionCode 58)

- USB: YK Manager now registers for YubiKeys (Yubico vendor ID 0x1050), so plugging one in offers "Always open YK Manager when YubiKey is connected". Choosing it makes YK Manager the default and grants USB access without a separate prompt. Android opens the main screen directly (as Yubico Authenticator does), and a plugged-in key does not interrupt a passkey prompt.
- USB: a YubiKey that is already plugged in is now read whenever the app comes to the front. Before, it could stay unseen when Android opened the app for the key, or after a passkey prompt, until it was unplugged.
- USB first: every action uses a plugged-in YubiKey, and an NFC tap is requested only when there is no key on USB or it cannot be opened or read. The prompt then says why (for example, USB access not granted). If listing passkeys fails, the reason is shown instead of quietly asking for the PIN again.
- USB keys that Android cuts off when the screen locks (Samsung's "Block USB connections while locked", on by default, and Android's Advanced Protection): YK Manager keeps the screen on while a key is plugged in and the app is open, and if the key was dropped, the tap prompt says so and suggests plugging it in again. Settings → USB explains the phone setting.
- Settings → USB status: a live view of the USB devices Android reports, whether YK Manager has access and "Open on plug-in" is on, and recent USB events (including when Android attaches and detaches the key), with Reconnect USB and Copy buttons for troubleshooting.
- Settings → USB: turn "Open YK Manager when a YubiKey is plugged in" on or off, with a shortcut to App info for clearing another app's default.

## v2.43 (versionCode 48)

- Accounts → QR from image now reads the picture with Google's ML Kit barcode reader (via Play
  services) first, which finds small codes in full-screen screenshots, codes with logos or rounded
  dots, and angled photos. The previous ZXing decoder remains the fallback. Decoding runs off the
  main thread, and an image with several codes prefers the otpauth one.
- QR from image also reads photos taken of a monitor: when the first pass finds nothing, the
  image is smoothed at a few strengths (removing the moiré a camera picks up from the screen's
  pixel grid) and tried again, also with a white margin added for codes cropped to their edge.

## v2.42 (versionCode 44)

- PIN entry now opens the number keypad: FIDO2 PIN (including the passkey sign-in sheet),
  PIV PIN and PUK, OpenPGP user PIN, admin PIN and reset code, and the PIN fields in Recipes.
  YubiKey PINs may contain letters, so each PIN field has a keyboard button to switch to the
  full keyboard and back. Passwords and secret keys still use the full keyboard

## v2.41 (versionCode 43)

- Factory reset moved from the side menu to a "Factory reset" section at the bottom of Settings.
  The reset cards and the typed RESET confirmation are unchanged

## v2.40 (versionCode 42)

- Printed inventory reports now have a 0.75 in margin on all four sides. v2.39 set the margin
  in the report's stylesheet, which Android's print system ignores, so text still reached the
  page edge. The margin is now set on the print job itself
## v2.39 (versionCode 41)

- Printed inventory reports now have page margins (18 mm top, 16 mm sides, 20 mm bottom).
  Previously Android's "Save as PDF" printer put text at the edge of the page
- Print layout tidied: a header rule under the title, shaded alternating rows, indented
  sub-groups, long values (fingerprints, serials) wrap inside the cell, and rows and headings
  are kept from splitting across pages
- Internal: OtpFeature split into OtpNdef (NFC tag reading and decoding), OtpSlotProgrammer
  (programming, delete, swap, HMAC), OtpOutputUpdater (output settings) and OtpCodec (pure
  encoding/decoding); no behaviour change
- Internal: NFC tap handling moved out of AppViewModel into NfcTapHandler; no behaviour change
- Unit tests for the NFC tap actions, OTP output classification, access codes, NDEF
  configuration records and slot-type evidence
- Build: GitHub Actions updated (checkout v7, setup-gradle v6, upload-artifact v7,
  download-artifact v8, OSV-Scanner 2.7.1); build-tool dependencies pulled in by the Android
  Gradle plugin raised to patched versions
- Docs: README feature list updated (Full inventory, pinned accounts, PIN-protected PIV
  management key), passkey fix history moved here, release cadence documented

## v2.38 (versionCode 40)

- Passkey registration now honors a site's choice of authenticator. When a site asks for a passkey
  stored in the phone itself (authenticatorAttachment "platform"), YK Manager no longer appears in
  Android's save sheet and nothing is written to the YubiKey. The check is repeated before the key is
  used, so an old sheet entry can't bypass it
- New option in Passkeys: "Offer the YubiKey when a site asks for a phone passkey" (off by default)
  to try saving on the YubiKey anyway; the site may still refuse it
- New passkeys are now reported as "cross-platform" (a roaming security key) instead of "platform",
  except when the user answers a platform-only request with that option on. Sign-in responses are unchanged
- The passkey log notes when a platform-only registration was skipped

## v2.37 (versionCode 39)

- Full inventory (new screen): one read collects every application the key supports (device,
  OTP slots, accounts, FIDO2/passkeys, PIV certificates, OpenPGP) into a single report. Print it
  or save it as a PDF through Android's print dialog, or share it as text. It lists configuration
  only, never secrets, PINs or codes
- Passkeys → Security settings (firmware 5.4+): turn Always require user verification on or off,
  raise the minimum PIN length (optionally shared with named websites) and force a PIN change
- Certificates → Attest: proves a key was generated on the YubiKey (firmware 4.3+) and saves the
  attestation certificate with the F9 intermediate as PEM
- Certificates → Move key to another slot, with or without its certificate, and Delete the private
  key only, keeping the certificate (firmware 5.7+)
- Management key → Protect with PIN: stores a random management key on the YubiKey, unlocked by
  the PIN, in the same format as ykman and Yubico Authenticator (legacy PIN-derived keys also work)
- Accounts → Pin to top: pinned accounts are starred and listed first (stored on this phone)
- Unit tests for the PIN-protected key objects and inventory rendering/escaping

## v2.36 (versionCode 38)

- Static passwords over NFC are now decoded to readable characters when copied (NFC tap → Copy),
  shown (Show NFC output, NFC tap → Show) or read on the OTP slots screen. YubiKit stores static
  passwords zero-padded to 38 bytes. Over USB the key types nothing for the padding, but over NFC
  it is part of the record, so the bytes weren't recognised as scan codes and the raw codes were
  copied
- Copy never puts unreadable control characters on the clipboard; it reports the problem instead
- Regression tests for padded passwords after the Yubico URI, a known text prefix and no prefix

## v2.35 (versionCode 37)

- OTP slots → Read over NFC on the slot the NFC tag doesn't send: the key's NFC (NDEF) tag only
  carries one slot (slot 1 by default), so reading slot 2 returned slot 1's OTP. The app now
  switches the NFC output to that slot for the read, keeping the same prefix and type, and switches
  it back, all in one tap. You can choose to leave it on the new slot, and enter an access code if
  one is set
- The app remembers which slot the NFC output sends, per key, and shows it on the OTP slots screen.
  The key can't report this, so until it is set in the app it is assumed to be slot 1
- A static password with an unrecognised prefix is never rewritten; the app asks you to set the NFC
  output instead

## v2.34 (versionCode 36)

- OTP slots → Read over NFC: fixed "Failed to read the NFC (NDEF) output. NDEF data missing or
  invalid". The button relied on the NDEF message Android caches during its own tag check, which
  the app turns off so Android doesn't open the OTP link itself. It now reads the tag directly,
  like the OTP decoder and Show NFC output already do
- Static passwords read this way are decoded from keyboard scan codes before the slot type is
  identified

## v2.33 (versionCode 35)

- NFC tap set to "Copy" or "Show the NDEF one-time password": a key whose NDEF output is a text
  record (text mode or a static password) no longer brings up Android's "New tag scanned" box
  with raw keyboard scan codes when YK Manager isn't in front. The tap now goes to YK Manager,
  which decodes it
- Copy: the password is copied, a short confirmation appears, and you return to the app you were
  using. Show: YK Manager opens with the decoded password
- Ordinary (non-YubiKey) NFC text stickers are ignored, and with any other tap action text tags are
  left to Android as before

## v2.32 (versionCode 34)

Maintenance release: code quality and dependency updates, no feature changes.

- Updated AndroidX Activity 1.13.0, Lifecycle 2.11.0, Core KTX 1.19.1 (now declared explicitly),
  Bouncy Castle 1.87 and Gradle 9.9.1
- PIV key generation uses YubiKit's current `generateKey` API instead of the deprecated one
- Kotlin idioms: `entries` instead of `values()`, KTX `SharedPreferences.edit {}`, `toUri()`,
  `Bitmap.scale()`, primitive `mutableIntStateOf` state, removed redundant casts and `!!`
- Themed (monochrome) launcher icon for Android 13+; round icon declared
- Kotlin compiler warnings 7 → 0 (two intentional, documented suppressions); Android Lint warnings 49 → 14 (the rest are legacy icon artwork or reviewed false positives)

## v2.31 (versionCode 33)

- OTP slots → OTP decoder: decrypt a Yubico OTP with the slot's AES key to see the private ID,
  usage and session counters, timer and random field; the checksum confirms the key is right
- Capture the OTP by touching the key (USB), Read over NFC, or paste an OTP or my.yubico.com link
- Optional expected private ID check; serial number shown when the public ID is serial-based
- Runs entirely on the phone; the key and results are never stored

## v2.30 (versionCode 32)

- Show NFC output: static passwords are now decoded correctly. Scan codes for digits 3–0,
  space, Tab, Enter and most punctuation are also printable bytes (some equal '#', '/', '='),
  so passwords containing them were split from the prefix in the wrong place and shown garbled
- The prefix is matched exactly when it is Yubico's default or one this app wrote; otherwise
  a stricter check is used
- Backslash and pipe are programmed with the standard US scan code (0x31); passwords
  written by older versions (0x32) still decode correctly
- The dialog lists the raw scan codes so the translation can be checked

## v2.29 (versionCode 31)

- Settings → OTP output: the Settings tab of the Windows YubiKey Personalization Tool —
  Tab before/after first part/after OTP, Enter, 0.5 s delays, output speed throttling
  (10/20/30 ms pacing), numeric keypad, fast trigger, send reference string, serial number
  visibility (button at startup, USB descriptor, API), invert LED and allow update
- Live preview of what a touch types; settings apply to every Yubico OTP, OATH-HOTP and static
  password slot the app programs
- OTP slots: "Update settings" rewrites a programmed keyboard slot's output settings without
  replacing its credential (requires Allow update, firmware 2.3+)
- Recipes: each slot step stores the output settings in effect when it was added
- Toolchain: AGP 9.5.1 with built-in Kotlin, Gradle 9.9, Compose BOM 2026.09, compileSdk 37
  (targetSdk stays 36); YubiKit 3.1.0 → 3.3.0 (new "FIDO over smart card" capability shown)

## v2.28 (versionCode 30)

- Passkeys: tap a passkey to see everything the YubiKey stores about it — relying party
  (ID, name, RP ID hash), user account (name, display name, user handle in hex/base64url/text),
  credential ID (hex and WebAuthn base64url), transports, credProtect policy, large-blob key
  presence, and the public key (algorithm, curve, coordinates, SHA-256 fingerprint)
- Each value can be copied individually or all at once; delete is available from the details view
- Credential enumeration now reads the full CTAP 2.1 response (credProtect, largeBlobKey)
- Dependency updates merged via Dependabot: Kotlin 2.4.21, coroutines 1.11.0, GitHub Actions

## v2.27 (versionCode 29)

- Security review: SCA (OSV), SAST (Semgrep) and Android Lint; see `docs/SECURITY-REVIEW.md`
- Bouncy Castle 1.78.1 → 1.86 (7 advisories closed); dependency lockfile added
- Backup/device-transfer exclusion rules for the encrypted OATH key store
- Copied codes and passwords are marked sensitive on the clipboard
- NFC "open link" accepts only http(s) URLs
- GitHub Actions: security scans, Dependabot, CI and release pipelines

## v2.26 (versionCode 28)

- NFC taps no longer leave YK Manager for the system NDEF handler
- Slots: "Show NFC output" and an opt-in switch to let the phone handle taps

## v2.25 (versionCode 27)

- "Remember on this phone" for OATH passwords now persists (Android Keystore, AES-GCM)
- "Forget password" button; remembered keys survive key removal

## v2.24 (versionCode 26)

- "QR from image" import fixed; clearer error messages

## v2.23 (versionCode 25)

- Static passwords delivered over NDEF are decoded from HID scan codes

## v2.22 (versionCode 24)

- QR scanning via the Google code scanner with ZXing fallback
- Import from Google Authenticator export QR codes

## v2.20 (versionCode 22)

- Passkey registration responses that sites and Chrome accept. When a site asks for attestation
  "none" (or doesn't specify), the response carries fmt "none" with a zero AAGUID, exactly as
  Chrome returns for security keys; many bank servers accept only "none". "direct", "indirect"
  and "enterprise" keep the YubiKey's own attestation
- `authenticatorData`, `publicKey` (DER SubjectPublicKeyInfo, named curve) and
  `publicKeyAlgorithm` are derived from the returned attestation object, because Chrome rejects a
  provider's registration if any of them differs from what it computes
  (`MakeCredentialResponseFromValue` in Chromium's `components/webauthn/json/value_conversions.cc`).
  `RegistrationResponseTest` covers both
- The diagnostics log records the requested and returned attestation format

## v2.19 (versionCode 21)

- Declare the passkey capability Android actually matches. The provider declared
  `android.credentials.TYPE_PUBLIC_KEY_CREDENTIAL`, but requests made through androidx.credentials
  (Chrome and apps) are typed `androidx.credentials.TYPE_PUBLIC_KEY_CREDENTIAL`. Android only asks
  providers whose capabilities match, so YK Manager was never asked, even as the default passkey
  service. Both spellings are now declared (`ProviderCapabilityTest` guards this)
- After updating, switch YK Manager off and on in Settings > Passwords, passkeys & accounts so
  Android re-reads it
