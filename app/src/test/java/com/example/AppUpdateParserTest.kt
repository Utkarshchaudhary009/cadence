package com.example

import com.example.data.update.AppUpdateParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppUpdateParserTest {

    @Test
    fun parseManifestJson_readsValidCiManifest() {
        val raw = """
            {
              "versionCode": 105,
              "versionName": "1.0.5",
              "tagName": "v1.0.5",
              "publishedAt": "2026-12-13T04:00:00Z",
              "preserveData": true,
              "releasePageUrl": "https://github.com/acme/cadence/releases/tag/v1.0.5",
              "downloadUrl": "https://github.com/acme/cadence/releases/download/v1.0.5/cadence-v1.0.5-release.apk",
              "releaseNotes": "- Improved chapter sync\n- Faster voice previews"
            }
        """.trimIndent()

        val info = AppUpdateParser.parseManifestJson(raw)
        assertNotNull(info)
        assertEquals(105, info!!.versionCode)
        assertEquals("1.0.5", info.versionName)
        assertTrue(info.preserveData)
        assertEquals(
            "https://github.com/acme/cadence/releases/tag/v1.0.5",
            info.preferredOpenUrl
        )
    }

    @Test
    fun parseManifestJson_readsChecksumAndApkSize() {
        val raw = """
            {
              "versionCode": 107,
              "versionName": "1.0.7",
              "buildType": "release",
              "releasePageUrl": "https://github.com/acme/cadence/releases/tag/v1.0.7",
              "downloadUrl": "https://github.com/acme/cadence/releases/download/v1.0.7/cadence-v1.0.7-release.apk",
              "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "apkSizeBytes": 1234567
            }
        """.trimIndent()

        val info = AppUpdateParser.parseManifestJson(raw)
        assertNotNull(info)
        assertEquals("a".repeat(64), info!!.sha256)
        assertEquals(1234567L, info.apkSizeBytes)
        assertTrue(info.hasInstallableApk)
    }

    @Test
    fun parseManifestJson_rejectsDebugBuildsAndMalformedChecksums() {
        val debugBuild = """
            {
              "versionCode": 108,
              "versionName": "1.0.8",
              "buildType": "debug",
              "releasePageUrl": "https://github.com/acme/cadence/releases/tag/v1.0.8",
              "downloadUrl": "https://github.com/acme/cadence/releases/download/v1.0.8/cadence-debug.apk"
            }
        """.trimIndent()
        val malformedChecksum = """
            {
              "versionCode": 109,
              "versionName": "1.0.9",
              "releasePageUrl": "https://github.com/acme/cadence/releases/tag/v1.0.9",
              "downloadUrl": "https://github.com/acme/cadence/releases/download/v1.0.9/cadence.apk",
              "sha256": "not-a-checksum"
            }
        """.trimIndent()

        assertNull(AppUpdateParser.parseManifestJson(debugBuild))
        assertNull(AppUpdateParser.parseManifestJson(malformedChecksum))
    }

    @Test
    fun parseManifestJson_rejectsInsecureHttpUrls() {
        val raw = """
            {
              "versionCode": 106,
              "versionName": "1.0.6",
              "releasePageUrl": "http://insecure.example.com/release",
              "downloadUrl": "http://insecure.example.com/app.apk"
            }
        """.trimIndent()

        assertNull(AppUpdateParser.parseManifestJson(raw))
    }

    @Test
    fun parseGitHubReleaseJson_extractsVersionApkAndBuildNumber() {
        val raw = """
            {
              "tag_name": "v1.0.12",
              "draft": false,
              "html_url": "https://github.com/acme/cadence/releases/tag/v1.0.12",
              "published_at": "2026-12-13T05:00:00Z",
              "body": "### Cadence 1.0.12 (Build 112)\nZero data loss update.",
              "assets": [
                {
                  "name": "cadence-v1.0.12-debug.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/acme/cadence/releases/download/v1.0.12/cadence-v1.0.12-debug.apk"
                },
                {
                  "name": "cadence-v1.0.12-release.apk",
                  "size": 2345000,
                  "browser_download_url": "https://github.com/acme/cadence/releases/download/v1.0.12/cadence-v1.0.12-release.apk"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdateParser.parseGitHubReleaseJson(raw)
        assertNotNull(info)
        assertEquals(112, info!!.versionCode)
        assertEquals("1.0.12", info.versionName)
        assertEquals(
            "https://github.com/acme/cadence/releases/download/v1.0.12/cadence-v1.0.12-release.apk",
            info.downloadUrl
        )
        assertEquals(2345000L, info.apkSizeBytes)
        assertTrue(info.hasInstallableApk)
    }


    @Test
    fun parseGitHubReleaseJson_parsesDigestAndFallsBackForDebugOnlyAssets() {
        val sha = "b".repeat(64)
        val withDigest = """
            {
              "tag_name": "v1.0.13",
              "draft": false,
              "html_url": "https://github.com/acme/cadence/releases/tag/v1.0.13",
              "body": "### Cadence 1.0.13 (Build 113)",
              "assets": [
                {
                  "name": "cadence-v1.0.13-release.apk",
                  "size": 2048,
                  "digest": "sha256:$sha",
                  "browser_download_url": "https://github.com/acme/cadence/releases/download/v1.0.13/cadence-v1.0.13-release.apk"
                }
              ]
            }
        """.trimIndent()
        val info = AppUpdateParser.parseGitHubReleaseJson(withDigest)
        assertNotNull(info)
        assertEquals(sha, info!!.sha256)
        assertEquals(2048L, info.apkSizeBytes)

        val malformedDigest = withDigest.replace("sha256:$sha", "sha256:not-a-digest")
        assertNull(AppUpdateParser.parseGitHubReleaseJson(malformedDigest))

        val debugOnly = """
            {
              "tag_name": "v1.0.14",
              "draft": false,
              "html_url": "https://github.com/acme/cadence/releases/tag/v1.0.14",
              "body": "### Cadence 1.0.14 (Build 114)",
              "assets": [
                {
                  "name": "cadence-v1.0.14-debug.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/acme/cadence/releases/download/v1.0.14/cadence-v1.0.14-debug.apk"
                }
              ]
            }
        """.trimIndent()
        val fallback = AppUpdateParser.parseGitHubReleaseJson(debugOnly)
        assertNotNull(fallback)
        assertFalse(fallback!!.hasInstallableApk)
        assertEquals(
            "https://github.com/acme/cadence/releases/tag/v1.0.14",
            fallback.downloadUrl
        )
    }

    @Test
    fun isSafeHttpsUrl_rejectsMalformedHostsAndEmbeddedCredentials() {
        assertTrue(AppUpdateParser.isSafeHttpsUrl("https://github.com/acme/cadence/releases"))
        assertFalse(AppUpdateParser.isSafeHttpsUrl("https:///missing-host.apk"))
        assertFalse(AppUpdateParser.isSafeHttpsUrl("https://user:secret@example.com/update.apk"))
        assertFalse(AppUpdateParser.isSafeHttpsUrl("http://example.com/update.apk"))
    }

    @Test
    fun isNewerVersion_handlesVersionCodeAndSemverAccurately() {
        assertTrue(AppUpdateParser.isNewerVersion(101, "1.0.1", 1, "1.0.0"))
        assertFalse(AppUpdateParser.isNewerVersion(101, "1.0.1", 101, "1.0.1"))
        assertFalse(AppUpdateParser.isNewerVersion(100, "1.0.0", 101, "1.0.1"))
        assertTrue(AppUpdateParser.isNewerVersion(0, "1.2.0", 1, "1.0.9"))
        assertTrue(AppUpdateParser.isNewerVersion(0, "v1.0.10", 1, "1.0.2"))
        assertFalse(AppUpdateParser.isNewerVersion(0, "1.0.0", 1, "1.0.0"))
    }
}
