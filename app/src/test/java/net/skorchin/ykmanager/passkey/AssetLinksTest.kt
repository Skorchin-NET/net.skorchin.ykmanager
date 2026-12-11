package net.skorchin.ykmanager.passkey

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Digital Asset Links matching: which native apps a site lets use its passkeys. */
class AssetLinksTest {

    private val pkg = "com.example.app"
    private val fp = "AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89"

    private fun statement(
        relation: String = "delegate_permission/common.get_login_creds",
        namespace: String = "android_app",
        packageName: String = pkg,
        fingerprint: String = fp,
    ) = """{"relation":["$relation"],"target":{"namespace":"$namespace","package_name":"$packageName","sha256_cert_fingerprints":["$fingerprint"]}}"""

    private fun grants(json: String) = CallerVerifier.assetLinksGrant(json, pkg, listOf(fp))

    @Test fun matchingAppIsAllowed() = assertTrue(grants("[${statement()}]"))

    @Test fun handleAllUrlsAlsoCounts() =
        assertTrue(grants("[${statement(relation = "delegate_permission/common.handle_all_urls")}]"))

    @Test fun fingerprintCaseDoesNotMatter() = assertTrue(grants("[${statement(fingerprint = fp.lowercase())}]"))

    @Test fun anyMatchingStatementIsEnough() =
        assertTrue(grants("[${statement(packageName = "com.other")},${statement()}]"))

    @Test fun otherPackageIsRefused() = assertFalse(grants("[${statement(packageName = "com.example.app.evil")}]"))

    @Test fun otherSigningKeyIsRefused() = assertFalse(grants("[${statement(fingerprint = fp.replace("AB", "00"))}]"))

    @Test fun unrelatedRelationIsRefused() =
        assertFalse(grants("[${statement(relation = "delegate_permission/common.use_as_origin")}]"))

    @Test fun webTargetIsRefused() = assertFalse(grants("[${statement(namespace = "web")}]"))

    @Test fun statementWithoutRelationOrTargetIsRefused() {
        assertFalse(grants("""[{"target":{"namespace":"android_app","package_name":"$pkg","sha256_cert_fingerprints":["$fp"]}}]"""))
        assertFalse(grants("""[{"relation":["delegate_permission/common.get_login_creds"]}]"""))
    }

    @Test fun emptyOrMalformedFilesGrantNothing() {
        listOf("[]", "", "{}", "not json", "[1]", "<html>redirect</html>").forEach { assertFalse(it, grants(it)) }
    }
}
