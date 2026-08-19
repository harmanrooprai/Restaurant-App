package com.harman.restaurantfinderplus.data.remote

/**
 * Overpass JSON response.
 *
 * Every field is nullable on purpose. Gson instantiates these without running the
 * constructor, so Kotlin default values are NOT applied to absent JSON fields - a
 * non-null `List` with a default would still arrive as null and crash on first use.
 */
data class OverpassResponse(
    val elements: List<OverpassElement>? = null,
    /**
     * Set when Overpass aborts a query. Crucially it still answers HTTP 200 with an empty
     * elements array, so without reading this a failed search is indistinguishable from a
     * genuine "nothing here" - and gets reported to the user as such.
     */
    val remark: String? = null
)

data class OverpassElement(
    val type: String? = null,
    val id: Long? = null,
    // Nodes carry lat/lon directly; ways and relations only get `center`,
    // and then only because the query asks for `out center`.
    val lat: Double? = null,
    val lon: Double? = null,
    val center: OverpassCenter? = null,
    val tags: Map<String, String>? = null
)

data class OverpassCenter(
    val lat: Double? = null,
    val lon: Double? = null
)
