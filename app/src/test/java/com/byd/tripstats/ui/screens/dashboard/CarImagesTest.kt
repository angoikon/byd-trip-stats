package com.byd.tripstats.ui.screens.dashboard

import com.byd.tripstats.R
import com.byd.tripstats.data.config.CarCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every catalog car has a body, and every body its picture, for the Essentials layout. Pure JVM. */
class CarImagesTest {

    @Test fun `every catalog car has a body`() {
        CarCatalog.allCars.forEach { car ->
            assertNotNull("${car.id} (${car.displayName}) has no CarBody in CarImages", CarImages.bodyFor(car.id))
        }
    }

    @Test fun `every body has a car`() {
        val used = CarCatalog.allCars.mapNotNull { CarImages.bodyFor(it.id) }.toSet()
        CarBody.entries.forEach { body ->
            assertTrue("$body has no car in the catalog", body in used)
        }
    }

    @Test fun `image names are unique resource names`() {
        val names = CarBody.entries.map { it.imageName }
        assertEquals(names.size, names.toSet().size)
        names.forEach { assertTrue("$it is not a valid resource name", Regex("[a-z][a-z0-9_]*").matches(it)) }
    }

    @Test fun `every body shows the picture its image name names`() {
        CarBody.entries.forEach { body ->
            val named = R.drawable::class.java.getField(body.imageName).getInt(null)
            assertEquals("$body shows the wrong picture", named, CarImages.imageFor(body))
        }
    }

    @Test fun `no car chosen has no body`() {
        assertNull(CarImages.bodyFor(null))
        assertNull(CarImages.bodyFor("UNKNOWN_CAR"))
    }

    @Test fun `trims and nameplates share their body`() {
        assertEquals(CarBody.SEAL, CarImages.bodyFor(CarCatalog.BYD_SEAL_EXCELLENCE.id))
        assertEquals(CarBody.SEAL_U, CarImages.bodyFor(CarCatalog.BYD_SEALION_6_DMI_PREMIUM.id))
        assertEquals(CarBody.SEAGULL, CarImages.bodyFor(CarCatalog.BYD_DOLPHIN_SURF_BOOST.id))
    }
}
