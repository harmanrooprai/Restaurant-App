package app.restaurantfinder

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.restaurantfinder.data.ReviewLink
import app.restaurantfinder.ui.RestaurantViewModel
import app.restaurantfinder.ui.SharedReviewUiState
import app.restaurantfinder.ui.screens.SharedReviewDialog
import app.restaurantfinder.ui.screens.CollectionDetailScreen
import app.restaurantfinder.ui.screens.CollectionsScreen
import app.restaurantfinder.ui.screens.RestaurantDetailScreen
import app.restaurantfinder.ui.screens.RestaurantListScreen
import app.restaurantfinder.ui.theme.RestaurantFinderPlusTheme

class MainActivity : ComponentActivity() {

    private val viewModel: RestaurantViewModel by viewModels {
        RestaurantViewModel.Factory((application as RestaurantFinderApp).repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only on a genuinely fresh start. A rotation, a configuration change and a
        // return from process death all hand back the same ACTION_VIEW intent, and
        // without this guard each one re-offered the review and stacked another detail
        // screen on the back stack. Testing savedInstanceState covers all three, which
        // clearing the intent would not: the system keeps its own copy.
        if (savedInstanceState == null) handleShareLink(intent)

        setContent {
            RestaurantFinderPlusTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()

                    val sharedReview by viewModel.sharedReview.collectAsStateWithLifecycle()

                    // Driven by state rather than navigation, because a link is handled
                    // in onCreate - before setContent runs, so before any navController
                    // exists to navigate with.
                    SharedReviewDialog(
                        state = sharedReview,
                        onAccept = { viewModel.acceptSharedReview(it) },
                        onSaveAnyway = { viewModel.acceptSharedReview(it, allowUnlocated = true) },
                        onDismiss = viewModel::dismissSharedReview
                    )

                    LaunchedEffect(sharedReview) {
                        val ready = sharedReview as? SharedReviewUiState.Ready
                            ?: return@LaunchedEffect

                        navController.navigate(
                            "detail/${ready.restaurantId}?from=${Uri.encode(ready.sender)}"
                        ) {
                            // Opening the same link twice shouldn't stack two copies of
                            // the same screen.
                            launchSingleTop = true
                        }
                        viewModel.dismissSharedReview()
                    }

                    NavHost(navController = navController, startDestination = "list") {
                        composable("list") {
                            RestaurantListScreen(
                                viewModel = viewModel,
                                onRestaurantClick = { id -> navController.navigate("detail/$id") },
                                onCollectionsClick = { navController.navigate("collections") }
                            )
                        }
                        composable(
                            // `from` is optional, so the three plain navigate("detail/$id")
                            // call sites keep working unchanged.
                            route = "detail/{id}?from={from}",
                            arguments = listOf(
                                navArgument("id") { type = NavType.LongType },
                                navArgument("from") {
                                    type = NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                }
                            )
                        ) { backStackEntry ->
                            val id = backStackEntry.arguments?.getLong("id") ?: 0L
                            RestaurantDetailScreen(
                                viewModel = viewModel,
                                restaurantId = id,
                                highlightReviewer = backStackEntry.arguments?.getString("from"),
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("collections") {
                            CollectionsScreen(
                                viewModel = viewModel,
                                onCollectionClick = { id ->
                                    navController.navigate("collection/$id")
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = "collection/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.LongType })
                        ) { backStackEntry ->
                            val id = backStackEntry.arguments?.getLong("id") ?: 0L
                            CollectionDetailScreen(
                                viewModel = viewModel,
                                collectionId = id,
                                onRestaurantClick = { restaurantId ->
                                    navController.navigate("detail/$restaurantId")
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Where a link arriving while the app is already open lands.
     *
     * Reached because the manifest declares launchMode="singleTop". Without it the
     * activity is "standard", so Android would build a *second* MainActivity - with its
     * own ViewModel - on top of the first, and this would never run.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareLink(intent)
    }

    /**
     * Pulls a shared review out of an incoming link.
     *
     * The payload is in the URL fragment, which `Uri.fragment` exposes without it ever
     * having been sent to any server. Anything unparseable is ignored rather than
     * reported: an unrecognised link is far more likely to be a stale or mangled one than
     * something the user needs an error about.
     */
    private fun handleShareLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return

        val fragment = intent.data?.fragment ?: return
        val shared = ReviewLink.decode(fragment) ?: return
        viewModel.offerSharedReview(shared)
    }
}
