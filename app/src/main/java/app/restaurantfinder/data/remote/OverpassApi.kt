package app.restaurantfinder.data.remote

import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * Overpass isn't REST - there are no query parameters to model. The entire request is
 * a raw Overpass QL program POSTed as the body, so this takes a RequestBody rather than
 * typed args and Retrofit just handles transport plus JSON deserialization.
 */
interface OverpassApi {

    @POST("api/interpreter")
    suspend fun query(@Body query: RequestBody): OverpassResponse
}

object OverpassQueries {

    /**
     * Every amenity value the app treats as somewhere to eat or drink.
     *
     * OSM splits these across separate tags rather than sub-typing one: fast food is
     * `amenity=fast_food`, not a restaurant with an attribute. Querying only `restaurant`
     * hid 906 of the 1,770 food places within 2 km of lower Manhattan.
     */
    val VENUE_AMENITIES = listOf(
        "restaurant",
        "fast_food",
        "cafe",
        "bar",
        "pub",
        "food_court",
        "ice_cream"
    )

    /**
     * `node` covers venues mapped as a single point, `way` covers those mapped as a
     * building outline. `out center tags` gives ways a synthesized centre point so both
     * kinds come back with usable coordinates.
     */
    fun nearbyRestaurants(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS
    ): String {
        val clauses = venueClauses(
            filter = "",
            around = "(around:$radiusMeters,$latitude,$longitude)"
        )

        return """
        [out:json][timeout:$timeoutSeconds];
        (
        $clauses
        );
        out center tags;
        """.trimIndent()
    }


    /**
     * Fetches one venue by OSM id, for resolving a shared review's restaurant when it
     * isn't already stored locally.
     *
     * [elementType] is the single-character kind carried in a share link ("n", "w" or
     * "r"). When it is known, only that clause is emitted - which both halves the work
     * and removes a real hazard: OSM numbers nodes, ways and relations in separate
     * spaces, so querying all three for one id can return several *different* venues and
     * leave the caller guessing which was meant. A link without a type still has to ask
     * for all three, and relation is included because the old query omitted it entirely,
     * making a relation-mapped venue impossible to import.
     */
    fun venueById(
        osmId: Long,
        elementType: String? = null,
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS
    ): String {
        val clauses = when (elementType) {
            ELEMENT_NODE -> listOf("node(id:$osmId);")
            ELEMENT_WAY -> listOf("way(id:$osmId);")
            ELEMENT_RELATION -> listOf("relation(id:$osmId);")
            else -> listOf("node(id:$osmId);", "way(id:$osmId);", "relation(id:$osmId);")
        }.joinToString("\n") { "  $it" }

        return """
        [out:json][timeout:$timeoutSeconds];
        (
        $clauses
        );
        out center tags;
        """.trimIndent()
    }

    const val ELEMENT_NODE = "n"
    const val ELEMENT_WAY = "w"
    const val ELEMENT_RELATION = "r"
    /**
     * One exact-match clause per amenity type, for both nodes and ways.
     *
     * Deliberately a union of `=` matches rather than the shorter
     * `["amenity"~"^(restaurant|fast_food|...)$"]`. Exact matches are index-backed, and the
     * broad name search already showed what a regex tag filter costs - the same query went
     * from 8 seconds to 60. There is no reason to gamble on it here.
     */
    private fun venueClauses(filter: String, around: String): String =
        VENUE_AMENITIES.joinToString("\n") { amenity ->
            """
            |  node["amenity"="$amenity"]$filter$around;
            |  way["amenity"="$amenity"]$filter$around;
            """.trimMargin()
        }

    /**
     * Finds restaurants by name over a wide radius. Filtering by name keeps the result set
     * tiny, which is what makes a 50 km search affordable where an unfiltered one at 5 km
     * already returns thousands of rows.
     *
     * [exact] picks between two very different queries. An `=` match is indexed and
     * returned in ~8s when measured over 50 km; the case-insensitive `~` regex has to scan
     * and took ~60s over the same area. Radius barely affects the regex form, so the cost
     * is the matching, not the ground covered.
     */
    fun restaurantsByName(
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        exact: Boolean,
        timeoutSeconds: Int = NAME_SEARCH_TIMEOUT_SECONDS
    ): String {
        val filter = if (exact) {
            """["name"="${escapeQueryLiteral(name)}"]"""
        } else {
            """["name"~"${escapeRegexLiteral(name)}",i]"""
        }

        val clauses = venueClauses(
            filter = filter,
            around = "(around:$radiusMeters,$latitude,$longitude)"
        )

        return """
        [out:json][timeout:$timeoutSeconds];
        (
        $clauses
        );
        out center tags;
        """.trimIndent()
    }

    /**
     * Escapes a value for an Overpass QL double-quoted string literal.
     *
     * The user's typed text is interpolated straight into a query language, so an
     * unescaped quote would either break the query or inject extra clauses into it. The
     * backslash must be handled first, otherwise it would re-escape the backslashes this
     * function itself introduces.
     */
    fun escapeQueryLiteral(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    /**
     * Escapes a value for use inside an Overpass regex match, on top of the string-literal
     * escaping above.
     *
     * Deliberately not Kotlin's Regex.escape(), which wraps its input in \Q…\E - a Java
     * construct Overpass's regex engine does not understand. Each metacharacter is escaped
     * individually instead. Ordinary restaurant names hit this immediately: "Mac's
     * (Downtown)" contains parentheses that would otherwise be read as a capture group.
     */
    fun escapeRegexLiteral(value: String): String {
        val escaped = buildString {
            value.forEach { char ->
                if (char in REGEX_METACHARACTERS) append('\\')
                append(char)
            }
        }
        return escapeQueryLiteral(escaped)
    }

    // Only genuine metacharacters. Escaping innocent punctuation such as '-' or '/' risks
    // producing an escape sequence the regex engine rejects outright.
    private const val REGEX_METACHARACTERS = "\\.[]{}()*+?^$|"

    private const val DEFAULT_TIMEOUT_SECONDS = 25

    // The broad name search measured just over 60s against the live API, so the
    // server-side budget has to comfortably exceed that or it aborts its own query.
    private const val NAME_SEARCH_TIMEOUT_SECONDS = 90
}
