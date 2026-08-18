package com.harman.restaurantfinderplus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.harman.restaurantfinderplus.ui.RestaurantViewModel
import com.harman.restaurantfinderplus.ui.screens.CollectionDetailScreen
import com.harman.restaurantfinderplus.ui.screens.CollectionsScreen
import com.harman.restaurantfinderplus.ui.screens.RestaurantDetailScreen
import com.harman.restaurantfinderplus.ui.screens.RestaurantListScreen
import com.harman.restaurantfinderplus.ui.theme.RestaurantFinderPlusTheme

class MainActivity : ComponentActivity() {

    private val viewModel: RestaurantViewModel by viewModels {
        RestaurantViewModel.Factory((application as RestaurantFinderApp).repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RestaurantFinderPlusTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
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
}
