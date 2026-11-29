package app.restaurantfinder.data

import app.restaurantfinder.data.remote.NominatimAddressDto
import app.restaurantfinder.data.remote.NominatimApi
import app.restaurantfinder.data.remote.NominatimReverseDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

/**
 * The address lookup's failure handling, which is what made addresses disappear.
 *
 * The old code caught every exception to null and wrote `addressLookupFailed = true` for
 * null - so a dropped connection, a timeout or a rate-limit response was recorded as
 * "this place has no address", permanently, with nothing in the app able to reset it. The
 * distinction these tests pin down is between *no answer* and *an answer with no address
 * in it*: only the second is evidence of anything.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AddressLookupTest {

    private val dao: RestaurantDao = mockk(relaxed = true)
    private val nominatim: NominatimApi = mockk()

    private val repository = RestaurantRepository(
        database = mockk<RestaurantDatabase>().also {
            every { it.restaurantDao() } returns dao
        },
        locationProvider = mockk(relaxed = true),
        api = mockk(relaxed = true),
        nominatimApi = nominatim
    )

    private val venue = Restaurant(
        id = 7,
        osmId = 123,
        name = "Bella",
        cuisine = "Italian",
        address = "",
        latitude = 40.7,
        longitude = -74.0
    )

    private fun reverseReturning(road: String?) = NominatimReverseDto(
        address = NominatimAddressDto(houseNumber = "270", road = road, city = "New York")
    )

    @Test
    fun `a resolved address is stored and not marked as a dead end`() = runTest {
        coEvery { nominatim.reverse(any(), any(), any(), any()) } returns
            reverseReturning("Broadway")

        repository.resolveAddress(venue)

        coVerify(exactly = 1) {
            dao.setAddress(id = 7, address = "270 Broadway, New York", failed = false)
        }
    }

    @Test
    fun `a network failure leaves the row retryable rather than recording a dead end`() = runTest {
        coEvery { nominatim.reverse(any(), any(), any(), any()) } throws IOException("offline")

        repository.resolveAddress(venue)

        // Nothing written at all: the row still has a blank address and an unset flag, so
        // the next attempt will actually run. This is the regression that mattered - one
        // bad moment used to hide a venue's address for the life of the install.
        coVerify(exactly = 0) { dao.setAddress(any(), any(), any()) }
    }

    @Test
    fun `an answer with no road is recorded as a dead end`() = runTest {
        // Somewhere with genuinely no addressable feature nearby. Worth remembering, so
        // it isn't looked up again on every reopen.
        coEvery { nominatim.reverse(any(), any(), any(), any()) } returns reverseReturning(null)

        repository.resolveAddress(venue)

        coVerify(exactly = 1) { dao.setAddress(id = 7, address = "", failed = true) }
    }

    @Test
    fun `an unlocated venue is never looked up`() = runTest {
        // 0,0 is the Gulf of Guinea. The old code reverse geocoded it anyway, got no road
        // back, and stamped the row as having no address - which is why a venue imported
        // from a link could never acquire one.
        repository.resolveAddress(venue.copy(latitude = 0.0, longitude = 0.0, hasLocation = false))

        coVerify(exactly = 0) { nominatim.reverse(any(), any(), any(), any()) }
        coVerify(exactly = 0) { dao.setAddress(any(), any(), any()) }
    }

    @Test
    fun `a venue that already has an address is not looked up`() = runTest {
        repository.resolveAddress(venue.copy(address = "270 Broadway"))

        coVerify(exactly = 0) { nominatim.reverse(any(), any(), any(), any()) }
    }

    @Test
    fun `a venue already marked as a dead end is not looked up again`() = runTest {
        repository.resolveAddress(venue.copy(addressLookupFailed = true))

        coVerify(exactly = 0) { nominatim.reverse(any(), any(), any(), any()) }
    }

    @Test
    fun `a retry clears the stored failure and looks up again`() = runTest {
        coEvery { nominatim.reverse(any(), any(), any(), any()) } returns
            reverseReturning("Broadway")

        repository.retryAddress(venue.copy(addressLookupFailed = true))

        // Both halves have to happen here: resolveAddress tests the flag on the object it
        // is handed, so clearing it in the database alone would be a silent no-op.
        coVerify(exactly = 1) { dao.clearAddressLookupFailure(7) }
        coVerify(exactly = 1) {
            dao.setAddress(id = 7, address = "270 Broadway, New York", failed = false)
        }
    }

    @Test
    fun `a retry on an unlocated venue does nothing`() = runTest {
        repository.retryAddress(
            venue.copy(latitude = 0.0, longitude = 0.0, hasLocation = false, addressLookupFailed = true)
        )

        coVerify(exactly = 0) { dao.clearAddressLookupFailure(any()) }
        coVerify(exactly = 0) { nominatim.reverse(any(), any(), any(), any()) }
    }

    @Test
    fun `the throttle does not change the outcome`() = runTest {
        // Two lookups in a row cross the 1.1s Nominatim interval. runTest skips the delay
        // virtually, so this stays fast while still exercising the path.
        coEvery { nominatim.reverse(any(), any(), any(), any()) } returns
            reverseReturning("Broadway")

        repository.resolveAddress(venue)
        repository.resolveAddress(venue.copy(id = 8))

        coVerify(exactly = 1) { dao.setAddress(id = 7, address = any(), failed = false) }
        coVerify(exactly = 1) { dao.setAddress(id = 8, address = any(), failed = false) }
    }
}
