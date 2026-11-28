package com.audioread.app.update

import android.content.Context
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppUpdateManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var tempCacheRoot: File
    private lateinit var fakeContext: Context

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempCacheRoot = Files.createTempDirectory("audioread_update_test").toFile()
        fakeContext = object : android.content.ContextWrapper(null) {
            override fun getCacheDir(): File = tempCacheRoot
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempCacheRoot.deleteRecursively()
    }

    @Test
    fun `semantic version comparison handles v prefixes, multi-digit patches, and prereleases`() {
        assertTrue(SemanticVersion.isNewer("v1.0.2", "1.0.1"))
        assertTrue(SemanticVersion.isNewer("1.10.0", "1.2.9"))
        assertTrue(SemanticVersion.isNewer("2.0.0", "1.99.99"))
        assertTrue(SemanticVersion.isNewer("1.2.0", "1.2.0-rc1"))
        assertFalse(SemanticVersion.isNewer("v1.0.1", "1.0.1"))
        assertFalse(SemanticVersion.isNewer("1.0.0", "1.0.1"))
        assertFalse(SemanticVersion.isNewer("1.2.0-beta1", "1.2.0"))
    }

    @Test
    fun `checkForUpdate returns UpdateAvailable and picks release APK`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "tag_name": "v1.0.5",
                  "name": "AudioRead v1.0.5",
                  "body": "Faster EPUB opening",
                  "html_url": "https://github.com/LelouchLamperougeLL/AudioRead/releases/tag/v1.0.5",
                  "draft": false,
                  "assets": [
                    {
                      "id": 1,
                      "name": "checksums.txt",
                      "url": "$baseUrl/assets/1",
                      "browser_download_url": "$baseUrl/dl/checksums.txt",
                      "size": 128
                    },
                    {
                      "id": 2,
                      "name": "app-release.apk",
                      "url": "$baseUrl/assets/2",
                      "browser_download_url": "$baseUrl/dl/app-release.apk",
                      "size": 25000000
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val manager = AppUpdateManager(
            appContext = fakeContext,
            baseClient = OkHttpClient(),
            apiBaseUrl = baseUrl
        )

        val res = manager.checkForUpdate(
            currentVersion = "1.0.2",
            owner = "LelouchLamperougeLL",
            repo = "AudioRead",
            token = ""
        )

        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        val avail = (res as UpdateCheckResult.UpdateAvailable).update
        assertEquals("1.0.5", avail.versionName)
        assertEquals("app-release.apk", avail.apkName)
        assertEquals("Faster EPUB opening", avail.releaseNotes)
    }

    @Test
    fun `checkForUpdate returns UpToDate when installed matches latest and PrivateRepoAuthNeeded on unauthenticated 404`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "tag_name": "v1.0.2",
                  "draft": false,
                  "assets": [
                    { "id": 2, "name": "app-release.apk", "url": "$baseUrl/assets/2", "browser_download_url": "$baseUrl/dl/app-release.apk", "size": 100 }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(MockResponse().setResponseCode(404))

        val manager = AppUpdateManager(fakeContext, OkHttpClient(), baseUrl)

        val upToDate = manager.checkForUpdate(currentVersion = "1.0.2", token = "")
        assertTrue(upToDate is UpdateCheckResult.UpToDate)

        val privateNeeded = manager.checkForUpdate(currentVersion = "1.0.2", token = "")
        assertTrue(privateNeeded is UpdateCheckResult.PrivateRepoAuthNeeded)
    }

    @Test
    fun `downloadApk with token strips Authorization header on 302 CDN redirect and verifies ZIP magic`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val fakeApkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00, 0x42)

        // Hop 1: GitHub API asset endpoint returns 302 redirect to CDN
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "$baseUrl/cdn/app-release.apk")
        )
        // Hop 2: CDN serves the APK bytes
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(fakeApkBytes))
        )

        val manager = AppUpdateManager(fakeContext, OkHttpClient(), baseUrl)
        val update = AvailableUpdate(
            versionName = "1.0.5",
            releaseName = "v1.0.5",
            releaseNotes = "",
            apkName = "app-release.apk",
            apkSizeBytes = fakeApkBytes.size.toLong(),
            apiAssetUrl = "$baseUrl/repos/owner/repo/releases/assets/2",
            browserDownloadUrl = "$baseUrl/dl/app-release.apk",
            htmlUrl = ""
        )

        val file = manager.downloadApk(update, token = "ghp_secret123")
        assertTrue(file.exists())
        assertEquals(fakeApkBytes.size.toLong(), file.length())

        val hop1 = server.takeRequest()
        assertEquals("Bearer ghp_secret123", hop1.getHeader("Authorization"))
        assertEquals("application/octet-stream", hop1.getHeader("Accept"))

        val hop2 = server.takeRequest()
        assertNull(hop2.getHeader("Authorization"))
        assertEquals("/cdn/app-release.apk", hop2.path)
    }

    @Test
    fun `downloadApk rejects non-APK HTML error payload`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>not an apk</html>"))

        val manager = AppUpdateManager(fakeContext, OkHttpClient(), baseUrl)
        val update = AvailableUpdate(
            versionName = "1.0.5",
            releaseName = "v1.0.5",
            releaseNotes = "",
            apkName = "app-release.apk",
            apkSizeBytes = 25L,
            apiAssetUrl = "",
            browserDownloadUrl = "$baseUrl/dl/app-release.apk",
            htmlUrl = ""
        )

        try {
            manager.downloadApk(update, token = "")
            fail("Expected IOException for invalid APK bytes")
        } catch (e: Exception) {
            assertTrue(e.message?.contains("not a valid APK") == true)
        }
    }

    @Test
    fun `effectiveToken uses only trimmed user token without baked-in secret`() {
        val manager = AppUpdateManager(fakeContext, OkHttpClient(), server.url("/").toString().trimEnd('/'))
        assertEquals("", manager.effectiveToken(""))
        assertEquals("", manager.effectiveToken("   "))
        assertEquals("ghp_user_pat", manager.effectiveToken("  ghp_user_pat  "))
    }
}
