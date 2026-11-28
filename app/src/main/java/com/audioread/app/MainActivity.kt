package com.audioread.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.audioread.app.auth.AuthResult
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.ui.auth.AuthScreen
import com.audioread.app.ui.library.LibraryScreen
import com.audioread.app.ui.library.LibraryViewModel
import com.audioread.app.ui.picker.DriveFolderPickerScreen
import com.audioread.app.ui.player.AudioPlayerScreen
import com.audioread.app.ui.reader.ReaderScreen
import com.audioread.app.ui.reader.ReaderViewModel
import com.audioread.app.ui.settings.SettingsScreen
import com.audioread.app.ui.theme.AudioReadTheme
import com.audioread.app.ui.update.AppUpdateDialogHost
import com.audioread.app.ui.update.rememberAppUpdateCoordinator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private object Routes {
    const val AUTH = "auth"
    const val PICKER = "picker"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val READER = "reader/{bookId}"
    const val PLAYER = "player/{bookId}"
    fun reader(bookId: String): String = "reader/${Uri.encode(bookId)}"
    fun player(bookId: String): String = "player/${Uri.encode(bookId)}"
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AudioReadApp).container

        setContent {
            AudioReadRoot(
                activity = this,
                container = container
            )
        }
    }
}

@Composable
private fun AudioReadRoot(
    activity: ComponentActivity,
    container: AppContainer
) {
    val scope = rememberCoroutineScope()
    val prefs by container.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = UserPreferences()
    )

    val updateCoordinator = rememberAppUpdateCoordinator(
        updateManager = container.appUpdateManager,
        prefsRepo = container.preferencesRepository
    )

    var startupChecked by remember { mutableStateOf(false) }
    var initialStartRoute by remember { mutableStateOf(Routes.AUTH) }
    var isSignedIn by remember { mutableStateOf(false) }
    var isAuthorizing by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val initialPrefs = container.preferencesRepository.preferences.first()
        val cachedCount = container.libraryRepository.getCachedBookCount()

        if (initialPrefs.driveSignedOut) {
            isSignedIn = false
            initialStartRoute = if (initialPrefs.localLibraryFolders.isNotEmpty() || cachedCount > 0) {
                Routes.LIBRARY
            } else {
                Routes.AUTH
            }
            startupChecked = true
        } else if (!initialPrefs.rootFolderId.isNullOrBlank() || initialPrefs.localLibraryFolders.isNotEmpty()) {
            initialStartRoute = Routes.LIBRARY
            startupChecked = true
            if (!initialPrefs.rootFolderId.isNullOrBlank()) {
                launch {
                    val token = runCatching { container.authManager.getCachedOrSilentToken() }.getOrNull()
                    isSignedIn = !token.isNullOrBlank()
                }
            }
        } else {
            val token = runCatching { container.authManager.getCachedOrSilentToken() }.getOrNull()
            isSignedIn = !token.isNullOrBlank()
            initialStartRoute = if (isSignedIn) Routes.PICKER else Routes.AUTH
            startupChecked = true
        }

        updateCoordinator.checkForUpdates(
            manual = false,
            userToken = initialPrefs.githubUpdateToken,
            skippedVersion = initialPrefs.skippedUpdateVersion
        )
    }

    val navController = rememberNavController()

    val authResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        isAuthorizing = false
        when (val res = container.authManager.handleResolutionResult(activity, activityResult.data)) {
            is AuthResult.Authorized -> {
                isSignedIn = true
                authError = null
                scope.launch { container.preferencesRepository.updateDriveSignedOut(false) }
                val dest = if (prefs.rootFolderId.isNullOrBlank()) Routes.PICKER else Routes.LIBRARY
                navController.navigate(dest) {
                    popUpTo(0) { inclusive = true }
                }
            }
            is AuthResult.Error -> {
                authError = res.message
            }
            is AuthResult.NeedsResolution -> Unit
        }
    }

    val startDriveAuthorization: () -> Unit = {
        scope.launch {
            isAuthorizing = true
            authError = null
            when (val res = container.authManager.authorize(activity)) {
                is AuthResult.Authorized -> {
                    isAuthorizing = false
                    isSignedIn = true
                    container.preferencesRepository.updateDriveSignedOut(false)
                    val dest = if (prefs.rootFolderId.isNullOrBlank()) Routes.PICKER else Routes.LIBRARY
                    navController.navigate(dest) {
                        popUpTo(0) { inclusive = true }
                    }
                }
                is AuthResult.NeedsResolution -> {
                    val req = IntentSenderRequest.Builder(res.pendingIntent.intentSender).build()
                    authResolutionLauncher.launch(req)
                }
                is AuthResult.Error -> {
                    isAuthorizing = false
                    authError = res.message
                }
            }
        }
    }

    val localRootPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                activity.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveTreeDisplayName(activity, treeUri)
            scope.launch {
                container.preferencesRepository.addLocalLibraryFolder(treeUri.toString(), displayName)
                navController.navigate(Routes.LIBRARY) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    AudioReadTheme(
        appSkin = prefs.appSkin,
        themeMode = prefs.appThemeMode,
        accentSwatch = prefs.accentSwatch
    ) {
        if (!startupChecked) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            NavHost(
                navController = navController,
                startDestination = initialStartRoute
            ) {
                composable(Routes.AUTH) {
                    AuthScreen(
                        isAuthorizing = isAuthorizing,
                        errorMessage = authError,
                        onConnectDriveClick = startDriveAuthorization,
                        onUseLocalFolderClick = { localRootPickerLauncher.launch(null) }
                    )
                }

                composable(Routes.PICKER) {
                    DriveFolderPickerScreen(
                        driveApi = container.driveApi,
                        canNavigateBack = !prefs.rootFolderId.isNullOrBlank(),
                        onNavigateBack = { navController.popBackStack() },
                        onFolderSelected = { folderId, folderName ->
                            scope.launch {
                                container.preferencesRepository.setRootFolder(folderId, folderName)
                                navController.navigate(Routes.LIBRARY) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        }
                    )
                }

                composable(Routes.LIBRARY) {
                    val libraryVm: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory(container))
                    val rootId = prefs.rootFolderId.orEmpty()
                    LibraryScreen(
                        viewModel = libraryVm,
                        rootFolderId = rootId,
                        onOpenBook = { bookId ->
                            navController.navigate(Routes.reader(bookId)) {
                                launchSingleTop = true
                            }
                        },
                        onOpenPlayer = { bookId ->
                            navController.navigate(Routes.player(bookId)) {
                                launchSingleTop = true
                            }
                        },
                        onOpenSettings = {
                            navController.navigate(Routes.SETTINGS)
                        },
                        onReauthorizeDrive = startDriveAuthorization
                    )
                }

                composable(
                    route = Routes.READER,
                    arguments = listOf(navArgument("bookId") { type = NavType.StringType })
                ) { backStackEntry ->
                    val encodedId = backStackEntry.arguments?.getString("bookId").orEmpty()
                    val bookId = Uri.decode(encodedId)
                    val readerVm: ReaderViewModel = viewModel(
                        key = "reader_$bookId",
                        factory = ReaderViewModel.Factory(bookId, container)
                    )
                    ReaderScreen(
                        viewModel = readerVm,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenFullPlayer = {
                            navController.navigate(Routes.player(bookId)) {
                                launchSingleTop = true
                            }
                        },
                        onReauthorizeDrive = startDriveAuthorization
                    )
                }

                composable(
                    route = Routes.PLAYER,
                    arguments = listOf(navArgument("bookId") { type = NavType.StringType })
                ) { backStackEntry ->
                    val encodedId = backStackEntry.arguments?.getString("bookId").orEmpty()
                    val bookId = Uri.decode(encodedId)
                    AudioPlayerScreen(
                        bookId = bookId,
                        container = container,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenSyncedReader = { targetBookId ->
                            navController.navigate(Routes.reader(targetBookId)) {
                                popUpTo(Routes.LIBRARY) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        onReauthorizeDrive = startDriveAuthorization
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        container = container,
                        updateCoordinator = updateCoordinator,
                        onNavigateBack = { navController.popBackStack() },
                        onChangeFolder = {
                            if (isSignedIn) {
                                navController.navigate(Routes.PICKER)
                            } else {
                                startDriveAuthorization()
                            }
                        },
                        onSignedOut = {
                            isSignedIn = false
                            navController.navigate(Routes.AUTH) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    )
                }
            }

            AppUpdateDialogHost(
                coordinator = updateCoordinator,
                userToken = prefs.githubUpdateToken
            )
        }
    }
}

private fun resolveTreeDisplayName(context: android.content.Context, treeUri: Uri): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
    if (docId.isNotBlank()) {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val queried = runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        val tail = docId.substringAfterLast(':').substringAfterLast('/')
        if (tail.isNotBlank()) return tail
    }
    return treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { "Local Books" }
        ?: "Local Books"
}
