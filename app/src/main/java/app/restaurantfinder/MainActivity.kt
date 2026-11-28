package app.restaurantfinder

import android.content.Intent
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
        handleShareLink(intent)

        setContent {
            RestaurantFinderPlusTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()

                    // Set once the imported review has been stored and its restaurant
                    // resolved, which may involve fetching the venue from OSM first.
                    val sharedTarget by viewModel.sharedReviewTarget.collectAsStateWithLifecycle()
                    LaunchedEffect(sharedTarget) {
                        sharedTarget?.let { id ->
                            navController.navigate("detail/$id")
                            viewModel.onSharedReviewOpened()
                        }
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
                            route = "detail/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.LongType })
                        ) { backStackEntry ->
                            val id = backStackEntry.arguments?.getLong("id") ?: 0L
                            RestaurantDetailScreen(
                                viewModel = viewModel,
                                restaurantId = id,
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

    /** The activity is single-instance by default, so a link arriving while open lands here. */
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
        viewModel.importSharedReview(shared)
    }
}
