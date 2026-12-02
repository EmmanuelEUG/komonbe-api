package com.upchiapas.komonbe.domain.service

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Immutable financial breakdown for a route or passenger sub-segment.
 */
data class FareBreakdown(
    val distanceKm: Double,
    val estimatedTotalTco: Double,
    val driverContribution: Double,
    val serviceFee: Double,
    val totalAmount: Double,
)

/**
 * Pure domain calculator enforcing KomonBe's non-profit sub-segment proration formula:
 * TCO = ($6.76/km * sub_km) -> driverContribution = TCO / (seats + 1) -> fee = 10% -> total.
 */
object FareProrationService {
    private val tcoPerKm = BigDecimal("6.76")
    private val serviceFeeRate = BigDecimal("0.10")
    private val oneThousand = BigDecimal("1000")

    /**
     * Computes exact collaborative cost proration for a given sub-distance and vehicle passenger capacity.
     */
    fun calculate(distanceMeters: Int, passengerCapacity: Int): FareBreakdown {
        require(distanceMeters > 0) { "La distancia debe ser mayor a cero" }
        require(passengerCapacity in 1..4) { "La capacidad de pasajeros debe estar entre 1 y 4" }

        val distanceKmBd = BigDecimal(distanceMeters).divide(oneThousand, 6, RoundingMode.HALF_UP)
        val totalOccupants = BigDecimal(passengerCapacity + 1)

        val totalTco = distanceKmBd.multiply(tcoPerKm).setScale(2, RoundingMode.HALF_UP)
        val driverContribution = distanceKmBd
            .multiply(tcoPerKm)
            .divide(totalOccupants, 2, RoundingMode.HALF_UP)
        val serviceFee = driverContribution
            .multiply(serviceFeeRate)
            .setScale(2, RoundingMode.HALF_UP)
        val totalAmount = driverContribution.add(serviceFee).setScale(2, RoundingMode.HALF_UP)

        return FareBreakdown(
            distanceKm = distanceKmBd.setScale(2, RoundingMode.HALF_UP).toDouble(),
            estimatedTotalTco = totalTco.toDouble(),
            driverContribution = driverContribution.toDouble(),
            serviceFee = serviceFee.toDouble(),
            totalAmount = totalAmount.toDouble(),
        )
    }
}
