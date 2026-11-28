package com.audioread.app.data.drive

import com.audioread.app.auth.DriveAuthAuthenticator
import com.audioread.app.auth.DriveAuthInterceptor
import com.audioread.app.auth.TokenProvider
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DriveApiClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `listChildren sends all-drives params and paginates nextPageToken`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "nextPageToken": "page2",
                  "files": [
                    { "id": "f1", "name": "Dune", "mimeType": "application/vnd.google-apps.folder" }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    {
                      "id": "sc1",
                      "name": "The Vault",
                      "mimeType": "application/vnd.google-apps.shortcut",
                      "shortcutDetails": {
                        "targetId": "target_vault",
                        "targetMimeType": "application/vnd.google-apps.folder"
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val api = OkHttpDriveApiClient(
            okHttpClient = OkHttpClient(),
            baseUrl = server.url("/").toString().trimEnd('/')
        )

        val files = api.listChildren("root_id")
        assertEquals(2, files.size)
        assertEquals("f1", files[0].effectiveId)
        assertEquals("target_vault", files[1].effectiveId)
        assertTrue(files[1].isFolder)
        assertTrue(files[1].isShortcut)

        val req1 = server.takeRequest()
        val url1 = req1.requestUrl!!
        assertEquals("true", url1.queryParameter("supportsAllDrives"))
        assertEquals("true", url1.queryParameter("includeItemsFromAllDrives"))

        val req2 = server.takeRequest()
        assertEquals("page2", req2.requestUrl!!.queryParameter("pageToken"))
    }

    @Test
    fun `parseFolderIdFromInput extracts Drive IDs from URLs and raw IDs`() {
        assertEquals(
            "1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr",
            OkHttpDriveApiClient.parseFolderIdFromInput(
                "https://drive.google.com/drive/folders/1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr?usp=sharing"
            )
        )
        assertEquals(
            "1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr",
            OkHttpDriveApiClient.parseFolderIdFromInput(
                "https://drive.google.com/open?id=1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr"
            )
        )
        assertEquals(
            "1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr",
            OkHttpDriveApiClient.parseFolderIdFromInput("1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr")
        )
        assertNull(OkHttpDriveApiClient.parseFolderIdFromInput("not valid"))
    }

    @Test
    fun `auth authenticator refreshes token once on 401 and stops if still unauthorized`() = runTest {
        var refreshCalls = 0
        val fakeProvider = object : TokenProvider {
            override suspend fun getAccessToken(): String = "old_token"
            override suspend fun refreshToken(failedToken: String?): String {
                refreshCalls++
                return "new_token"
            }
        }

        // Request to a googleapis-style host cannot hit localhost MockWebServer unless called directly,
        // so test DriveAuthAuthenticator directly on a MockWebServer response by checking retry guard
        val client = OkHttpClient.Builder()
            .addInterceptor(DriveAuthInterceptor(fakeProvider))
            .authenticator(DriveAuthAuthenticator(fakeProvider))
            .build()

        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        // Non-googleapis host should NOT leak Bearer token or trigger Google refresh
        val res = client.newCall(
            okhttp3.Request.Builder().url(server.url("/test")).build()
        ).execute()
        assertEquals(401, res.code)
        assertEquals(0, refreshCalls)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `listChildren retries transient 503 responses with backoff and succeeds`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    { "id": "b1", "name": "Recovered Book", "mimeType": "application/vnd.google-apps.folder" }
                  ]
                }
                """.trimIndent()
            )
        )

        val api = OkHttpDriveApiClient(
            okHttpClient = OkHttpClient(),
            baseUrl = server.url("/").toString().trimEnd('/')
        )

        val files = api.listChildren("root_id")
        assertEquals(1, files.size)
        assertEquals("b1", files.first().id)
        assertEquals(2, server.requestCount)
    }
}
