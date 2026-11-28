package com.audioread.app.auth

import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

sealed interface AuthResult {
    data class Authorized(val accessToken: String) : AuthResult
    data class NeedsResolution(val pendingIntent: PendingIntent) : AuthResult
    data class Error(val message: String) : AuthResult
}

interface TokenProvider {
    suspend fun getAccessToken(): String?
    suspend fun refreshToken(failedToken: String? = null): String?
}

class GoogleAuthManager(
    private val appContext: Context
) : TokenProvider {

    private val driveReadonlyScope = Scope(DRIVE_READONLY_SCOPE)
    private val tokenMutex = Mutex()

    @Volatile
    private var cachedToken: String? = null

    private val _isAuthorized = MutableStateFlow(false)
    val isAuthorized: StateFlow<Boolean> = _isAuthorized.asStateFlow()

    private val _authRequiredEvent = MutableStateFlow(false)
    val authRequiredEvent: StateFlow<Boolean> = _authRequiredEvent.asStateFlow()

    suspend fun authorize(activityContext: Context = appContext): AuthResult = tokenMutex.withLock {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(driveReadonlyScope))
                .build()

            val result = Identity.getAuthorizationClient(activityContext)
                .authorize(request)
                .await()

            val pending = result.pendingIntent
            if (result.hasResolution() && pending != null) {
                _authRequiredEvent.value = true
                AuthResult.NeedsResolution(pending)
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    cachedToken = token
                    _isAuthorized.value = true
                    _authRequiredEvent.value = false
                    AuthResult.Authorized(token)
                } else {
                    _isAuthorized.value = false
                    AuthResult.Error("Authorization succeeded without an access token.")
                }
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Google Drive authorization failed.")
        }
    }

    fun handleResolutionResult(activityContext: Context = appContext, data: Intent?): AuthResult {
        return try {
            val result = Identity.getAuthorizationClient(activityContext)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                cachedToken = token
                _isAuthorized.value = true
                _authRequiredEvent.value = false
                AuthResult.Authorized(token)
            } else {
                AuthResult.Error("Google Drive sign-in was cancelled or returned no token.")
            }
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "Failed to complete Google Drive authorization.")
        }
    }

    suspend fun getCachedOrSilentToken(): String? = tokenMutex.withLock {
        val current = cachedToken
        if (!current.isNullOrBlank()) return current
        return requestSilentTokenLocked()
    }

    override suspend fun getAccessToken(): String? = getCachedOrSilentToken()

    suspend fun clearAndRefreshToken(failedToken: String? = null): String? = tokenMutex.withLock {
        val current = cachedToken
        val cleanFailed = failedToken?.trim()?.ifBlank { null }
        if (cleanFailed != null && !current.isNullOrBlank() && current != cleanFailed) {
            return@withLock current
        }
        val toClear = cleanFailed ?: current
        if (current == toClear || cleanFailed == null) {
            cachedToken = null
        }
        if (!toClear.isNullOrBlank()) {
            runCatching {
                val clearReq = ClearTokenRequest.builder()
                    .setToken(toClear)
                    .build()
                Identity.getAuthorizationClient(appContext)
                    .clearToken(clearReq)
                    .await()
            }
        }
        return@withLock requestSilentTokenLocked()
    }

    override suspend fun refreshToken(failedToken: String?): String? = clearAndRefreshToken(failedToken)

    private suspend fun requestSilentTokenLocked(): String? {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(driveReadonlyScope))
                .build()
            val result = Identity.getAuthorizationClient(appContext)
                .authorize(request)
                .await()
            if (result.hasResolution()) {
                _isAuthorized.value = false
                _authRequiredEvent.value = true
                null
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    cachedToken = token
                    _isAuthorized.value = true
                    _authRequiredEvent.value = false
                    token
                } else {
                    _isAuthorized.value = false
                    _authRequiredEvent.value = true
                    null
                }
            }
        } catch (_: Exception) {
            _isAuthorized.value = false
            _authRequiredEvent.value = true
            null
        }
    }

    suspend fun signOut() = tokenMutex.withLock {
        val old = cachedToken
        cachedToken = null
        _isAuthorized.value = false
        _authRequiredEvent.value = false
        if (!old.isNullOrBlank()) {
            runCatching {
                Identity.getAuthorizationClient(appContext)
                    .clearToken(ClearTokenRequest.builder().setToken(old).build())
                    .await()
            }
        }
        runCatching {
            val revokeReq = RevokeAccessRequest.builder()
                .setScopes(listOf(driveReadonlyScope))
                .build()
            Identity.getAuthorizationClient(appContext)
                .revokeAccess(revokeReq)
                .await()
        }
    }

    companion object {
        const val DRIVE_READONLY_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    }
}
