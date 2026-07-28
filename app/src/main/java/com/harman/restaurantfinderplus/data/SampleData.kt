package com.harman.restaurantfinderplus.data

/** Seed data for local development/testing before Phase 2 wires up live OSM results. */
object SampleData {
    val restaurants = listOf(
        Restaurant(name = "Bella Napoli", cuisine = "Italian", address = "12 Elm St", latitude = 40.7128, longitude = -74.0060),
        Restaurant(name = "Sakura Sushi", cuisine = "Japanese", address = "45 Maple Ave", latitude = 40.7138, longitude = -74.0050),
        Restaurant(name = "Taco Fiesta", cuisine = "Mexican", address = "78 Oak Blvd", latitude = 40.7148, longitude = -74.0070),
        Restaurant(name = "Golden Dragon", cuisine = "Chinese", address = "23 Pine St", latitude = 40.7118, longitude = -74.0040),
        Restaurant(name = "Curry House", cuisine = "Indian", address = "56 Birch Rd", latitude = 40.7158, longitude = -74.0080),
        Restaurant(name = "Le Petit Bistro", cuisine = "French", address = "89 Cedar Ln", latitude = 40.7108, longitude = -74.0030),
        Restaurant(name = "The Greek Spot", cuisine = "Greek", address = "34 Walnut St", latitude = 40.7168, longitude = -74.0090),
        Restaurant(name = "Burger Barn", cuisine = "American", address = "67 Chestnut Ave", latitude = 40.7098, longitude = -74.0020),
        Restaurant(name = "Pho Real", cuisine = "Vietnamese", address = "90 Spruce Blvd", latitude = 40.7178, longitude = -74.0100),
        Restaurant(name = "Falafel King", cuisine = "Middle Eastern", address = "11 Willow Dr", latitude = 40.7088, longitude = -74.0010)
    )
}
