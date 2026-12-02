package com.upchiapas.komonbe.domain.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FareProrationServiceTest {

    @Test
    fun `should calculate exact full route fare when distance is 20km and capacity is 4`() {
        val result = FareProrationService.calculate(distanceMeters = 20_000, passengerCapacity = 4)

        assertEquals(20.0, result.distanceKm)
        assertEquals(135.20, result.estimatedTotalTco)
        assertEquals(27.04, result.driverContribution)
        assertEquals(2.70, result.serviceFee)
        assertEquals(29.74, result.totalAmount)
    }

    @Test
    fun `should calculate exact proportional sub-segment fare when passenger travels 12_5km`() {
        val result = FareProrationService.calculate(distanceMeters = 12_500, passengerCapacity = 4)

        assertEquals(12.5, result.distanceKm)
        assertEquals(84.50, result.estimatedTotalTco)
        assertEquals(16.90, result.driverContribution)
        assertEquals(1.69, result.serviceFee)
        assertEquals(18.59, result.totalAmount)
    }

    @Test
    fun `should guarantee driver never recovers 100 percent of vehicle TCO`() {
        val result = FareProrationService.calculate(distanceMeters = 15_000, passengerCapacity = 4)
        val maxDriverCollection = result.driverContribution * 4
        assertTrue(maxDriverCollection < result.estimatedTotalTco)
    }

    @Test
    fun `should throw IllegalArgumentException when capacity is outside 1 to 4 range`() {
        assertThrows<IllegalArgumentException> {
            FareProrationService.calculate(distanceMeters = 5_000, passengerCapacity = 5)
        }
    }
}
