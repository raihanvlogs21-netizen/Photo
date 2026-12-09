package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.archive.ArchiveScreen
import com.example.ui.archive.ArchiveViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.authStateFlow
import com.example.ui.auth.signOutUser
import com.example.ui.capture.CaptureScreen
import com.example.ui.capture.CaptureViewModel
import com.example.ui.review.ReviewScreen
import com.example.ui.review.ReviewViewModel
import com.example.ui.sync.SyncScreen
import com.example.ui.sync.SyncViewModel
import com.example.ui.theme.SplitLineTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.serialization.Serializable

@Serializable
data object CaptureRoute

@Serializable
data class ReviewRoute(val captureId: Long)

@Serializable
data object ArchiveRoute

@Serializable
data object SyncRoute

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = SplitLineContainer(applicationContext)
        setContent {
            SplitLineTheme {
                SplitLineRoot(container = appContainer)
            }
        }
    }
}

@Composable
fun SplitLineRoot(container: SplitLineContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        val uid = user.uid
        LaunchedEffect(uid) {
            container.cloudSyncRepository.ensureUserProfile(
                displayName = user.displayName ?: "SplitLine Official",
                email = user.email
            )
        }
        key(uid) {
            SplitLineNavApp(
                container = container,
                currentUserId = uid,
                onSignOut = {
                    signOutUser(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@Composable
fun SplitLineNavApp(
    container: SplitLineContainer,
    currentUserId: String,
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()

    val captureFactory = remember(container, currentUserId) {
        CaptureViewModel.Factory(
            captureRepository = container.captureRepository,
            settingsRepository = container.settingsRepository,
            cameraEngine = container.cameraEngine,
            audioGunDetector = container.audioGunDetector,
            syncManager = container.syncManager
        )
    }
    val archiveFactory = remember(container, currentUserId) {
        ArchiveViewModel.Factory(container.captureRepository, currentUserId)
    }
    val syncFactory = remember(container, currentUserId) {
        SyncViewModel.Factory(
            syncManager = container.syncManager,
            settingsRepository = container.settingsRepository,
            audioGunDetector = container.audioGunDetector
        )
    }

    NavHost(
        navController = navController,
        startDestination = CaptureRoute
    ) {
        composable<CaptureRoute> {
            val vm: CaptureViewModel = viewModel(key = currentUserId, factory = captureFactory)
            CaptureScreen(
                viewModel = vm,
                onOpenReview = { captureId ->
                    navController.navigate(ReviewRoute(captureId))
                },
                onOpenArchive = {
                    navController.navigate(ArchiveRoute)
                },
                onOpenSync = {
                    navController.navigate(SyncRoute)
                },
                onSignOut = onSignOut
            )
        }

        composable<ReviewRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ReviewRoute>()
            val reviewFactory = remember(container, currentUserId, route.captureId) {
                ReviewViewModel.Factory(route.captureId, container.captureRepository)
            }
            val vm: ReviewViewModel = viewModel(
                key = "${currentUserId}_${route.captureId}",
                factory = reviewFactory
            )
            ReviewScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable<ArchiveRoute> {
            val vm: ArchiveViewModel = viewModel(key = currentUserId, factory = archiveFactory)
            ArchiveScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenCapture = { captureId ->
                    navController.navigate(ReviewRoute(captureId))
                }
            )
        }

        composable<SyncRoute> {
            val vm: SyncViewModel = viewModel(key = currentUserId, factory = syncFactory)
            SyncScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
