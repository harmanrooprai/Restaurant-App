package app.restaurantfinder.data

import android.content.Context
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A review someone else shared with you, attached to a restaurant.
 *
 * Separate from the venue's own row because many friends can review one place, and their
 * opinions must never be confused with your own rating.
 */
@Entity(
    tableName = "friend_reviews",
    foreignKeys = [
        ForeignKey(
            entity = Restaurant::class,
            parentColumns = ["id"],
            childColumns = ["restaurantId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("restaurantId"),
        // One review per person per place: opening the same link twice updates their
        // review rather than stacking duplicates.
        Index(value = ["restaurantId", "reviewerName"], unique = true)
    ]
)
data class FriendReview(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val restaurantId: Long,
    val reviewerName: String,
    val rating: Int,
    val note: String,
    val receivedAt: Long = System.currentTimeMillis()
)

/**
 * The name attached to reviews you share.
 *
 * Plain SharedPreferences rather than DataStore or a Room table - it is one string, read
 * rarely, and never needs to be observed or queried.
 */
class UserProfile(context: Context) {

    private val prefs = context.getSharedPreferences("profile", Context.MODE_PRIVATE)

    var displayName: String
        get() = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_DISPLAY_NAME, value.trim().take(MAX_NAME_LENGTH)).apply()
        }

    val hasDisplayName: Boolean get() = displayName.isNotBlank()

    companion object {
        private const val KEY_DISPLAY_NAME = "display_name"

        /** Keeps the share payload short; a name longer than this is a nickname anyway. */
        const val MAX_NAME_LENGTH = 40
    }
}
