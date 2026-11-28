package com.audioread.app.auth

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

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

    private fun shouldAttachAuth(request: Request): Boolean {
        val host = request.url.host.lowercase()
        return host.endsWith("googleapis.com") || host.endsWith("googleusercontent.com")
    }
}

class DriveAuthAuthenticator(
    private val tokenProvider: TokenProvider
) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) {
            return null
        }
        val host = response.request.url.host.lowercase()
        if (!host.endsWith("googleapis.com") && !host.endsWith("googleusercontent.com")) {
            return null
        }
        val newToken = runBlocking { tokenProvider.refreshToken() }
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
