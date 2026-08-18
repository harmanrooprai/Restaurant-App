package com.harman.restaurantfinderplus.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A user-named grouping of restaurants, e.g. "Date night" or "Cheap lunch". */
@Entity(
    tableName = "collections",
    indices = [Index(value = ["name"], unique = true)]
)
data class Collection(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

/**
 * Joins restaurants to collections.
 *
 * A separate table rather than a column on either side, because the relationship is
 * many-to-many: one restaurant belongs in several collections, and each collection holds
 * many restaurants.
 *
 * CASCADE on both sides so deleting a collection - or a restaurant - can't leave rows
 * pointing at something that no longer exists.
 */
@Entity(
    tableName = "restaurant_collection",
    primaryKeys = ["restaurantId", "collectionId"],
    foreignKeys = [
        ForeignKey(
            entity = Restaurant::class,
            parentColumns = ["id"],
            childColumns = ["restaurantId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Collection::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    // The filter query looks up by collection, and Room warns about un-indexed foreign
    // keys causing full scans on parent updates.
    indices = [Index("collectionId")]
)
data class RestaurantCollectionCrossRef(
    val restaurantId: Long,
    val collectionId: Long
)

/**
 * A collection plus its size, for the management screen.
 *
 * Not an entity - it's a query projection, so the count is computed on read rather than
 * stored and kept in sync on every membership change.
 */
data class CollectionWithCount(
    val id: Long,
    val name: String,
    val restaurantCount: Int
)
