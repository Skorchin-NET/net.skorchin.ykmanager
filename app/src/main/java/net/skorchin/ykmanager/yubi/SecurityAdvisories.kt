package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.management.FormFactor

/**
 * Yubico security advisories (YSA) that affect YubiKey hardware, matched against the
 * firmware of the connected key. YubiKey firmware can't be updated, so a match stays true
 * for the life of the key; the card only explains it and points to Yubico's advisory.
 *
 * The list ships with the app (no network). Advisories that only affect desktop or server
 * software (pam-u2f, libfido2, yubihsm-shell, YubiKey Manager, webauthn-server-core, ...)
 * are left out because they say nothing about the key itself.
 *
 * Sources: https://www.yubico.com/support/security-advisories/ (checked 2026-12-19).
 */
object SecurityAdvisories {

    /** Date the list below was last checked against Yubico's advisory index. */
    const val CHECKED_THROUGH = "December 2026"
    const val INDEX_URL = "https://www.yubico.com/support/security-advisories/"

    enum class Severity(val label: String, val rank: Int) {
        LOW("Low", 1),
        MODERATE("Moderate", 2),
        NOT_RATED("Not rated by Yubico", 2),
    }

    /** What FobHelm knows about the key, reduced to plain values so the rules are easy to test. */
    data class KeyFacts(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val isFips: Boolean = false,
        val isSecurityKey: Boolean = false,
        val isBio: Boolean = false,
        /** YubiKey 5 NFC (USB-A keychain with NFC), the only model YSA-2020-04 applies to. */
        val isFiveNfc: Boolean = false,
    ) {
        val code: Int get() = major * 10_000 + minor * 100 + patch
        val versionText: String get() = "$major.$minor.$patch"
    }

    data class Advisory(
        val id: String,
        val title: String,
        val severity: Severity,
        val cve: String?,
        /** One line for the Home card. */
        val summary: String,
        /** Firmware range in plain words, as Yubico states it. */
        val affected: String,
        /** What an attacker would need. */
        val attackNeeds: String,
        /** When it actually matters for this user (the condition the app can't see). */
        val appliesWhen: String,
        /** Practical next steps. */
        val whatToDo: String,
        val url: String,
        val matches: (KeyFacts) -> Boolean,
    )

    private fun v(major: Int, minor: Int, patch: Int) = major * 10_000 + minor * 100 + patch

    val all: List<Advisory> = listOf(
        Advisory(
            id = "YSA-2025-02",
            title = "FIDO PIN protocol out of conformance",
            severity = Severity.LOW,
            cve = "CVE-2025-29991",
            summary = "The key checks only part of a PIN protocol signature. Hard to exploit.",
            affected = "YubiKey 5, 5 FIPS and Security Key Series 5.4.1 to 5.7.3; YubiKey Bio 5.5.0 to 5.7.3. Fixed in 5.7.4.",
            attackNeeds = "Local access to the phone or computer the key is used with, plus a lot of effort. The FIDO protocol has other protections, so Yubico rates it Low (CVSS 2.2).",
            appliesWhen = "Only passkeys and FIDO2 PIN checks are involved. OTP, Authenticator codes, smart card and OpenPGP are not.",
            whatToDo = "Nothing urgent. Keep control of the key and only install software you trust on the devices you use it with.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2025-02/",
            matches = { k -> k.major == 5 && k.code >= v(5, 4, 1) && k.code < v(5, 7, 4) },
        ),
        Advisory(
            id = "YSA-2024-03",
            title = "EUCLEAK: ECDSA private key recovery",
            severity = Severity.MODERATE,
            cve = "CVE-2024-45678",
            summary = "Someone holding the key with lab equipment could copy its ECC keys. RSA keys are not affected.",
            affected = "YubiKey 5, 5 FIPS, 5 CSPN and Security Key Series before 5.7.0; YubiKey Bio before 5.7.2.",
            attackNeeds = "Physical possession of the key, specialized equipment, and knowledge of the accounts to target. Depending on the setup, also the username, password or PIN. Yubico rates it Moderate (CVSS 4.9).",
            appliesWhen = "Mostly passkeys (FIDO uses ECDSA by default). Smart card (PIV) and OpenPGP are affected only if they hold elliptic-curve (ECC) keys.",
            whatToDo = "For high-risk accounts, replace the key with one on firmware 5.7 or newer. In smart card and OpenPGP, use RSA or Ed25519 keys instead of ECC. Report a lost key quickly so its passkeys can be removed.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2024-03/",
            matches = { k ->
                k.major == 5 && if (k.isBio) k.code < v(5, 7, 2) else k.code < v(5, 7, 0)
            },
        ),
        Advisory(
            id = "YSA-2024-02",
            title = "FIDO relying party enumeration",
            severity = Severity.LOW,
            cve = "CVE-2024-35311",
            summary = "Someone with the key could see which sites hold its passkeys, but not the passkeys.",
            affected = "YubiKey 5 and Security Key Series up to 5.4.3 (fixed in 5.7.0); YubiKey Bio up to 5.6.3 (fixed in 5.6.4); YubiKey 5 FIPS up to 5.4.3 (fixed in 5.7.2).",
            attackNeeds = "Physical possession of the key, or local access to the phone or computer it is used with. Yubico rates it Low (CVSS 3.3).",
            appliesWhen = "Only discoverable passkeys (the ones listed on FobHelm's Passkeys screen). Passkeys used with a password, OTP, Authenticator codes, smart card and OpenPGP are not affected.",
            whatToDo = "Nothing urgent. If the list of sites on your key is sensitive, use non-discoverable credentials where a site offers them.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2024-02/",
            matches = { k ->
                k.major == 5 && when {
                    k.isBio -> k.code < v(5, 6, 4)
                    else -> k.code <= v(5, 4, 3)
                }
            },
        ),
        Advisory(
            id = "YSA-2020-04",
            title = "OTP access code not checked for NFC updates",
            severity = Severity.NOT_RATED,
            cve = "CVE-2020-15001",
            summary = "An OTP slot's access code doesn't stop someone from changing its NFC settings.",
            affected = "YubiKey 5 NFC with firmware 5.0.0 to 5.2.6 and 5.3.0 to 5.3.1. Other YubiKey 5 models are not affected.",
            attackNeeds = "Holding the key near an NFC reader. It could expose OTPs or static passwords in a slot you didn't set to be read over NFC.",
            appliesWhen = "Only if you set an access code on an OTP slot. If you never set one, or don't use the OTP slots, this doesn't apply.",
            whatToDo = "If you use an access code but not OTP over NFC, turn OTP off for NFC in Applications. If a slot holds a static password, change that password.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2020-04/",
            matches = { k ->
                k.isFiveNfc && !k.isFips && !k.isSecurityKey && k.major == 5 &&
                    ((k.code >= v(5, 0, 0) && k.code <= v(5, 2, 6)) || (k.code >= v(5, 3, 0) && k.code <= v(5, 3, 1)))
            },
        ),
        Advisory(
            id = "YSA-2019-02",
            title = "Reduced initial randomness on FIPS keys",
            severity = Severity.NOT_RATED,
            cve = null,
            summary = "Right after power-up, the first random values this FIPS key uses are weaker.",
            affected = "YubiKey FIPS Series (YubiKey 4 FIPS) with firmware 4.4.2 and 4.4.4. Fixed in 4.4.5.",
            attackNeeds = "Depends on the use. Uses that rely on ECDSA are at higher risk; Yubico's advisory has a table by use case.",
            appliesWhen = "Mostly smart card and OpenPGP keys made or used right after the key was plugged in. Yubico OTP and the programmable slots are not affected.",
            whatToDo = "Yubico ran a replacement program for these keys. Contact Yubico support for a replacement and move your accounts to the new key.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2019-02/",
            matches = { k -> k.major == 4 && k.minor == 4 && (k.patch == 2 || k.patch == 4) },
        ),
        Advisory(
            id = "YSA-2018-01",
            title = "OATH password can be removed on YubiKey NEO",
            severity = Severity.MODERATE,
            cve = null,
            summary = "Someone with the key could remove the Authenticator password and read your codes.",
            affected = "YubiKey NEO before firmware 3.5.0 (OATH applet before 1.0.1).",
            attackNeeds = "Physical possession of the key. The account secrets themselves can't be copied off the key.",
            appliesWhen = "Only if you store Authenticator (TOTP/HOTP) accounts on the key and protect them with a password.",
            whatToDo = "If your password prompt ever disappears, assume the key was tampered with. For accounts that matter, move them to a newer key.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2018-01/",
            matches = { k -> k.major == 3 && k.code < v(3, 5, 0) },
        ),
        Advisory(
            id = "YSA-2017-01",
            title = "ROCA: weak RSA keys made on the key",
            severity = Severity.NOT_RATED,
            cve = "CVE-2017-15361",
            summary = "RSA keys generated on this key can be broken from their public key alone.",
            affected = "YubiKey 4 with firmware 4.2.6 to 4.3.4. Fixed in 4.3.5.",
            attackNeeds = "Only the public key, which is often public (certificates, published PGP keys). No access to the YubiKey is needed.",
            appliesWhen = "Only RSA keys that were generated on the key in smart card (PIV) or OpenPGP. ECC keys, imported keys, passkeys, OTP and Authenticator codes are not affected.",
            whatToDo = "Replace any RSA key that was generated on this key: in smart card, generate an ECC key instead; for RSA (or OpenPGP), make the key on a computer and import it. Then revoke and reissue the old certificates.",
            url = "https://www.yubico.com/support/security-advisories/ysa-2017-01/",
            matches = { k -> k.major == 4 && k.code >= v(4, 2, 6) && k.code <= v(4, 3, 4) },
        ),
    )

    fun forFacts(facts: KeyFacts): List<Advisory> =
        all.filter { it.matches(facts) }.sortedByDescending { it.severity.rank }

    /** Facts for a connected key, or null when its firmware version is unknown. */
    fun factsFor(k: KeyInfo): KeyFacts? {
        val ver = k.version ?: return null
        val d = k.deviceInfo
        return KeyFacts(
            major = ver.major.toInt(),
            minor = ver.minor.toInt(),
            patch = ver.micro.toInt(),
            isFips = d?.isFips ?: false,
            isSecurityKey = d?.isSky ?: false,
            isBio = k.isBio,
            isFiveNfc = d != null && d.formFactor == FormFactor.USB_A_KEYCHAIN && d.hasTransport(Transport.NFC),
        )
    }

    fun forKey(k: KeyInfo): List<Advisory> = factsFor(k)?.let { forFacts(it) } ?: emptyList()
}
