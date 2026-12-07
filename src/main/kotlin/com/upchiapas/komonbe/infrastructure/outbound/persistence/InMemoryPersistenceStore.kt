package com.upchiapas.komonbe.infrastructure.outbound.persistence

import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.ContactMessage
import com.upchiapas.komonbe.domain.model.DeviceRegistration
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.TripRoute
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.Vehicle
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicInteger

/**
 * Thread-safe in-memory state store used when STORAGE_MODE=memory or PostgreSQL is not running locally.
 */
class InMemoryPersistenceStore {
    val lock = Mutex()
    val userSeq = AtomicInteger(1)
    val vehicleSeq = AtomicInteger(1)
    val routeSeq = AtomicInteger(1)
    val bookingSeq = AtomicInteger(1)
    val contactSeq = AtomicInteger(1)
    val deviceSeq = AtomicInteger(1)

    val users = linkedMapOf<Int, User>()
    val vehiclesByDriver = linkedMapOf<Int, Vehicle>()
    val routes = linkedMapOf<Int, TripRoute>()
    val routePolylines = linkedMapOf<Int, List<GeoPoint>>()
    val bookings = linkedMapOf<Int, Booking>()
    val contactMessages = linkedMapOf<Int, ContactMessage>()
    val devices = linkedMapOf<Int, DeviceRegistration>()
}
