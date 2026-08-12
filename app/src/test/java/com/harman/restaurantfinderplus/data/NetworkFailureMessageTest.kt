package com.harman.restaurantfinderplus.data

import io.mockk.mockk
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Overpass failures need different advice depending on cause. Getting this wrong is not
 * cosmetic: telling someone to retry a query that was rejected for being too expensive
 * makes them burn another rate-limit slot for a guaranteed second failure.
 */
class NetworkFailureMessageTest {

    private val repository = RestaurantRepository(
        database = mockk(relaxed = true),
        locationProvider = mockk(relaxed = true),
        api = mockk(relaxed = true),
        nominatimApi = mockk(relaxed = true)
    )

    private fun httpError(code: Int) = HttpException(
        Response.error<Any>(code, "".toResponseBody("text/plain".toMediaType()))
    )

    @Test
    fun `rate limiting tells the user waiting will help`() {
        val message = repository.describeNetworkFailure(httpError(429))
        assertTrue(message, message.contains("Wait", ignoreCase = true))
    }

    @Test
    fun `a server timeout does not tell the user to simply retry`() {
        val message = repository.describeNetworkFailure(httpError(504))
        // Retrying an over-budget query fails identically and costs another slot.
        assertFalse(
            "504 must not advise a plain retry: $message",
            message.contains("try again", ignoreCase = true)
        )
        assertTrue(message, message.contains("narrower", ignoreCase = true))
    }

    @Test
    fun `rate limiting and server timeouts do not share a message`() {
        assertFalse(
            repository.describeNetworkFailure(httpError(429)) ==
                repository.describeNetworkFailure(httpError(504))
        )
    }

    @Test
    fun `other http errors report their code rather than guessing`() {
        val message = repository.describeNetworkFailure(httpError(400))
        assertTrue(message, message.contains("400"))
    }

    @Test
    fun `a socket timeout suggests narrowing rather than blaming the connection`() {
        val message = repository.describeNetworkFailure(SocketTimeoutException("timeout"))
        assertTrue(message, message.contains("narrower", ignoreCase = true))
    }

    @Test
    fun `connectivity problems mention the connection`() {
        // UnknownHostException is an IOException, and must not be caught by the
        // SocketTimeoutException branch that precedes it.
        val message = repository.describeNetworkFailure(UnknownHostException("no dns"))
        assertTrue(message, message.contains("connection", ignoreCase = true))
    }

    @Test
    fun `a generic IO failure still produces something readable`() {
        val message = repository.describeNetworkFailure(IOException("boom"))
        assertTrue(message.isNotBlank())
    }
}
