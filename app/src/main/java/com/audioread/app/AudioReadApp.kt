package com.audioread.app

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.audioread.app.auth.DriveAuthAuthenticator
import com.audioread.app.auth.DriveAuthInterceptor
import com.audioread.app.auth.GoogleAuthManager
import com.audioread.app.data.db.AudioReadDatabase
import com.audioread.app.data.drive.DriveApi
import com.audioread.app.data.drive.OkHttpDriveApiClient
import com.audioread.app.data.prefs.UserPreferencesRepository
import com.audioread.app.data.repository.LibraryRepository
import com.audioread.app.data.repository.SyncCoordinator
import com.audioread.app.playback.PlaybackController
import com.audioread.app.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(appContext: Context) {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val authManager: GoogleAuthManager = GoogleAuthManager(appContext)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(appContext)
    val database: AudioReadDatabase = AudioReadDatabase.getInstance(appContext)

    val authOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(DriveAuthInterceptor(authManager))
        .authenticator(DriveAuthAuthenticator(authManager))
        .build()

    val driveApi: DriveApi = OkHttpDriveApiClient(authOkHttpClient)
    val libraryRepository: LibraryRepository = LibraryRepository(appContext, database, driveApi)
    val syncCoordinator: SyncCoordinator = SyncCoordinator(appScope, libraryRepository, preferencesRepository)
    val playbackController: PlaybackController = PlaybackController(appContext, libraryRepository)
    val appUpdateManager: AppUpdateManager = AppUpdateManager(appContext)
}

class AudioReadApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(container.authOkHttpClient)
            .crossfade(true)
            .build()
    }
}
