package com.audioread.app.auth

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.util.Locale

internal fun isTrustedGoogleApiHost(host: String): Boolean {
    val normalized = host.trim().lowercase(Locale.US)
    if (normalized.isEmpty()) return false
    return normalized == "googleapis.com" ||
        normalized.endsWith(".googleapis.com") ||
        normalized == "googleusercontent.com" ||
        normalized.endsWith(".googleusercontent.com")
}

class DriveAuthInterceptor(
    private val tokenProvider: TokenProvider
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (!shouldAttachAuth(original)) {
            return chain.proceed(original)
        }
        if (original.header("Authorization") != null) {
            return chain.proceed(original)
        }
        val token = runBlocking { tokenProvider.getAccessToken() }
        val updated = if (!token.isNullOrBlank()) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(updated)
    }

    private fun shouldAttachAuth(request: Request): Boolean = isTrustedGoogleApiHost(request.url.host)
}

class DriveAuthAuthenticator(
    private val tokenProvider: TokenProvider
) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) {
            return null
        }
        if (!isTrustedGoogleApiHost(response.request.url.host)) {
            return null
        }
        val failedToken = response.request.header("Authorization")
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.ifBlank { null }
        val newToken = runBlocking { tokenProvider.refreshToken(failedToken) }
        if (newToken.isNullOrBlank()) {
            return null
        }
        return response.request.newBuilder()
            .header("Authorization", "Bearer $newToken")
            .build()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
