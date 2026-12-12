package dev.caraalink.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The update checker runs against a fork's own releases now, and verifies the file it downloaded.
 * Both halves are pure enough to pin here without a network or a device.
 */
class UpdateCheckerTest {

    @Test
    fun aStrictlyNewerReleaseIsOffered() {
        assertTrue(UpdateChecker.isNewer(latest = "1.4.6", installed = "1.4.5-beta1"))
        assertTrue(UpdateChecker.isNewer(latest = "1.4.10", installed = "1.4.9"))
    }

    @Test
    fun theSameVersionIsNotAnUpdate() {
        assertFalse(UpdateChecker.isNewer(latest = "1.4.5", installed = "1.4.5"))
    }

    @Test
    fun aBuildAheadOfTheLatestReleaseIsNeverDowngraded() {
        // The case that matters after a rebuild onto 1.3.0: the fork's latest release is v1.4.2,
        // but this APK is 1.4.5-beta1. Offering v1.4.2 fails to install (downgrade) and looks broken.
        assertFalse(UpdateChecker.isNewer(latest = "1.4.2", installed = "1.4.5-beta1"))
        assertFalse(UpdateChecker.isNewer(latest = "1.3.0", installed = "1.4.5-beta1"))
        assertFalse(UpdateChecker.isNewer(latest = "1.9.9", installed = "1.10.0"))
    }

    @Test
    fun partsCompareNumericallyNotAsText() {
        assertTrue(UpdateChecker.isNewer(latest = "1.10.0", installed = "1.9.0"))
        assertFalse(UpdateChecker.isNewer(latest = "1.9.0", installed = "1.10.0"))
    }

    @Test
    fun missingAndSuffixedPartsCountAsZero() {
        assertTrue(UpdateChecker.isNewer(latest = "1.5", installed = "1.4.9"))
        assertFalse(UpdateChecker.isNewer(latest = "1.4.0", installed = "1.4"))
        assertFalse(UpdateChecker.isNewer(latest = "1.4.0-beta1", installed = "1.4.0"))
    }

    @Test
    fun aPrereleaseIsRecognised() {
        assertTrue(UpdateChecker.isPrerelease("1.4.5-beta1"))
        assertTrue(UpdateChecker.isPrerelease("1.5.0-rc2"))
        assertFalse(UpdateChecker.isPrerelease("1.4.5"))
        assertFalse(UpdateChecker.isPrerelease("1.4"))
    }

    @Test
    fun theDigestFieldIsReadAsAPlainHexHash() {
        val hash = "0235707830357001c242aedf0e1bd73fcab9b7977ff60405ba1f48ba6b46e34a"

        assertEquals(hash, UpdateChecker.sha256FromDigest("sha256:$hash"))
        // GitHub could change the casing around it; the hash is hex either way.
        assertEquals(hash, UpdateChecker.sha256FromDigest("SHA256:${hash.uppercase()}"))
    }

    @Test
    fun anUnusableDigestMeansUnverifiedNotBlocked() {
        // A release published before GitHub added the field, and anything that is not a full
        // sha256 in the expected shape: no hash to compare, so the old behaviour applies.
        assertNull(UpdateChecker.sha256FromDigest(null))
        assertNull(UpdateChecker.sha256FromDigest(""))
        assertNull(UpdateChecker.sha256FromDigest("sha512:${"a".repeat(128)}"))
        assertNull(UpdateChecker.sha256FromDigest("sha256:abc"))
        assertNull(UpdateChecker.sha256FromDigest("sha256:${"z".repeat(64)}"))
    }

    @Test
    fun aDamagedDownloadIsCaughtBeforeTheInstallerSeesIt() {
        val file = File.createTempFile("update", ".apk")
        try {
            file.writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
            // A hash of some other bytes -- what a truncated or mangled download looks like.
            val other = "0f41b1f7e2cbbd1d02ea4fb1e2b1b60f4b0aa6b1a5dfb8fd9c0f6c8c3d4d9f6a"

            assertFalse(UpdateChecker.matchesSha256(file, other))
            assertFalse(UpdateChecker.matchesSha256(file, ""))
        } finally {
            file.delete()
        }
    }

    @Test
    fun aFileHashesToItsOwnDigest() {
        val file = File.createTempFile("update", ".apk")
        try {
            file.writeBytes("not really an APK".toByteArray())
            // sha256 of "not really an APK", computed independently of the app's hex helper.
            val expected = java.security.MessageDigest.getInstance("SHA-256")
                .digest("not really an APK".toByteArray())
                .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

            assertTrue(UpdateChecker.matchesSha256(file, expected))
            assertTrue(UpdateChecker.matchesSha256(file, expected.uppercase()))

            // One byte off and it is refused.
            file.writeBytes("not really an APk".toByteArray())
            assertFalse(UpdateChecker.matchesSha256(file, expected))
        } finally {
            file.delete()
        }
    }
}
