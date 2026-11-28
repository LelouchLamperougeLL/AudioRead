package com.audioread.app.auth

import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthHostValidationTest {

    @Test
    fun `isTrustedGoogleApiHost accepts Google API domains and rejects lookalikes`() {
        assertTrue(isTrustedGoogleApiHost("www.googleapis.com"))
        assertTrue(isTrustedGoogleApiHost("googleapis.com"))
        assertTrue(isTrustedGoogleApiHost("storage.googleapis.com"))
        assertTrue(isTrustedGoogleApiHost("lh3.googleusercontent.com"))
        assertTrue(isTrustedGoogleApiHost("Drive.GoogleUserContent.com"))

        assertFalse(isTrustedGoogleApiHost("evilgoogleapis.com"))
        assertFalse(isTrustedGoogleApiHost("googleapis.com.evil.com"))
        assertFalse(isTrustedGoogleApiHost("mygoogleusercontent.com"))
        assertFalse(isTrustedGoogleApiHost("googleusercontent.com.attacker.net"))
        assertFalse(isTrustedGoogleApiHost("api.github.com"))
        assertFalse(isTrustedGoogleApiHost(""))
        assertFalse(isTrustedGoogleApiHost("   "))
    }

    @Test
    fun `authenticator forwards failedToken only for trusted Google API hosts`() = runTest {
        val observedFailedTokens = mutableListOf<String?>()
        val provider = object : TokenProvider {
            override suspend fun getAccessToken(): String = "initial"
            override suspend fun refreshToken(failedToken: String?): String {
                observedFailedTokens += failedToken
                return "refreshed_2"
            }
        }
        val authenticator = DriveAuthAuthenticator(provider)

        val untrustedReq = Request.Builder()
            .url("https://evilgoogleapis.com/drive/v3/files")
            .header("Authorization", "Bearer expired_1")
            .build()
        val untrustedRes = Response.Builder()
            .request(untrustedReq)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()
        assertNull(authenticator.authenticate(null, untrustedRes))
        assertTrue(observedFailedTokens.isEmpty())

        val trustedReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files")
            .header("Authorization", "Bearer expired_1")
            .build()
        val trustedRes = Response.Builder()
            .request(trustedReq)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()
        val retried = authenticator.authenticate(null, trustedRes)
        assertNotNull(retried)
        assertEquals("Bearer refreshed_2", retried?.header("Authorization"))
        assertEquals(listOf("expired_1"), observedFailedTokens)
    }
}
