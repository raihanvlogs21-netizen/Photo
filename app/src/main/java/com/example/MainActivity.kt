package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.archive.ArchiveScreen
import com.example.ui.archive.ArchiveViewModel
import com.example.ui.capture.CaptureScreen
import com.example.ui.capture.CaptureViewModel
import com.example.ui.review.ReviewScreen
import com.example.ui.review.ReviewViewModel
import com.example.ui.sync.SyncScreen
import com.example.ui.sync.SyncViewModel
import com.example.ui.theme.SplitLineTheme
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
                SplitLineNavApp(container = appContainer)
            }
        }
    }
}

@Composable
fun SplitLineNavApp(container: SplitLineContainer) {
    val navController = rememberNavController()

    val captureFactory = remember(container) {
        CaptureViewModel.Factory(
            captureRepository = container.captureRepository,
            settingsRepository = container.settingsRepository,
            cameraEngine = container.cameraEngine,
            audioGunDetector = container.audioGunDetector,
            syncManager = container.syncManager
        )
    }
    val archiveFactory = remember(container) {
        ArchiveViewModel.Factory(container.captureRepository)
    }
    val syncFactory = remember(container) {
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
            val vm: CaptureViewModel = viewModel(factory = captureFactory)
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
                }
            )
        }

        composable<ReviewRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ReviewRoute>()
            val reviewFactory = remember(container, route.captureId) {
                ReviewViewModel.Factory(route.captureId, container.captureRepository)
            }
            val vm: ReviewViewModel = viewModel(factory = reviewFactory)
            ReviewScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable<ArchiveRoute> {
            val vm: ArchiveViewModel = viewModel(factory = archiveFactory)
            ArchiveScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenCapture = { captureId ->
                    navController.navigate(ReviewRoute(captureId))
                }
            )
        }

        composable<SyncRoute> {
            val vm: SyncViewModel = viewModel(factory = syncFactory)
            SyncScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
