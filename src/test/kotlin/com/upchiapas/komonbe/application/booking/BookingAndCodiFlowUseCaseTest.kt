package com.upchiapas.komonbe.application.booking

import com.upchiapas.komonbe.domain.exception.AuthorizationException
import com.upchiapas.komonbe.domain.model.Booking
import com.upchiapas.komonbe.domain.model.BookingStatus
import com.upchiapas.komonbe.domain.model.CodiCharge
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.User
import com.upchiapas.komonbe.domain.model.UserRole
import com.upchiapas.komonbe.domain.port.BookingRepositoryPort
import com.upchiapas.komonbe.domain.port.CodiPaymentPort
import com.upchiapas.komonbe.domain.port.PushNotificationPort
import com.upchiapas.komonbe.domain.port.UserRepositoryPort
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant

class BookingAndCodiFlowUseCaseTest {
    private val bookingRepo = mockk<BookingRepositoryPort>()
    private val userRepo = mockk<UserRepositoryPort>()
    private val codiPort = mockk<CodiPaymentPort>()
    private val pushPort = mockk<PushNotificationPort>()

    private val createQrUseCase = CreateDriverCodiOrderUseCase(bookingRepo, codiPort)
    private val webhookUseCase = ProcessCodiWebhookUseCase(bookingRepo, userRepo, codiPort, pushPort)

    private fun sampleBooking(status: BookingStatus = BookingStatus.RESERVED) = Booking(
        id = 45,
        routeId = 12,
        passengerId = 2,
        passengerName = "Ana López",
        driverId = 1,
        driverName = "Emmanuel Urbina",
        vehicleLabel = "Nissan Versa • DSK-892-A",
        pickupPoint = GeoPoint(16.7481, -93.1140),
        dropoffPoint = GeoPoint(16.6780, -93.1020),
        pickupLabel = "Plaza Las Américas",
        dropoffLabel = "Terán",
        subDistanceMeters = 12_500,
        driverContribution = 16.90,
        serviceFee = 1.69,
        amount = 18.59,
        status = status,
        codiReference = if (status == BookingStatus.PENDING_PAYMENT) "KMB-20261125-0045" else null,
        estimatedPickupTime = Instant.now().plusSeconds(600),
        estimatedDropoffTime = Instant.now().plusSeconds(1800),
    )

    @Test
    fun `should forbid passenger from generating driver-side CoDi QR order`() = runBlocking {
        coEvery { bookingRepo.findById(45) } returns sampleBooking()

        assertThrows<AuthorizationException> {
            createQrUseCase(bookingId = 45, driverId = 99)
        }
        Unit
    }

    @Test
    fun `should generate CoDi QR order for driver and move booking to PENDING_PAYMENT`() = runBlocking {
        val reserved = sampleBooking(BookingStatus.RESERVED)
        val pending = reserved.copy(status = BookingStatus.PENDING_PAYMENT, codiReference = "KMB-20261125-0045")
        val charge = CodiCharge(
            codiReference = "KMB-20261125-0045",
            qrPayload = "{\"TYP\":20,\"AMO\":18.59}",
            paymentProvider = "api.pey",
            expiresAt = Instant.now().plusSeconds(600),
        )

        coEvery { bookingRepo.findById(45) } returns reserved
        coEvery { codiPort.createQrCharge(45, 12, any(), 18.59, any()) } returns charge
        coEvery { bookingRepo.saveCodiOrder(45, any(), charge.qrPayload) } returns pending

        val (updated, returnedCharge) = createQrUseCase(bookingId = 45, driverId = 1)

        assertEquals(BookingStatus.PENDING_PAYMENT, updated.status)
        assertEquals("api.pey", returnedCharge.paymentProvider)
    }

    @Test
    fun `should mark PAID and notify both driver and passenger concurrently when webhook settles`() = runBlocking {
        val pending = sampleBooking(BookingStatus.PENDING_PAYMENT)
        val paid = pending.copy(status = BookingStatus.PAID, paidAt = Instant.now())

        every { codiPort.verifyWebhookSignature(any(), any()) } returns true
        coEvery { bookingRepo.findByCodiReference("KMB-20261125-0045") } returns pending
        coEvery { bookingRepo.markPaymentResult("KMB-20261125-0045", BookingStatus.PAID, "PEY_TX_1", any()) } returns paid
        coEvery { userRepo.findById(1) } returns User(1, "Emmanuel", "e@gmail.com", "h", UserRole.DRIVER, fcmToken = "drv_tok")
        coEvery { userRepo.findById(2) } returns User(2, "Ana López", "a@gmail.com", "h", UserRole.PASSENGER, fcmToken = "pax_tok")
        coEvery { pushPort.sendToDevice("drv_tok", any(), any(), any()) } returns true
        coEvery { pushPort.sendToDevice("pax_tok", any(), any(), any()) } returns true

        val confirmation = webhookUseCase(
            rawBody = "{}",
            signatureHeader = null,
            codiReference = "KMB-20261125-0045",
            paymentStatus = "PAID",
            providerTransactionId = "PEY_TX_1",
        )

        assertEquals(BookingStatus.PAID, confirmation.status)
        assertTrue(confirmation.driverNotified)
        assertTrue(confirmation.passengerNotified)
        coVerify(exactly = 1) { pushPort.sendToDevice("drv_tok", any(), any(), match { it["eventType"] == "PAYMENT_RECEIVED_DRIVER" }) }
        coVerify(exactly = 1) { pushPort.sendToDevice("pax_tok", any(), any(), match { it["eventType"] == "PAYMENT_CONFIRMED_PASSENGER" }) }
    }

    @Test
    fun `should generate passenger refund QR and settle REFUNDED when driver scans it`() = runBlocking {
        val paid = sampleBooking(BookingStatus.PAID)
        val refundPending = paid.copy(
            status = BookingStatus.REFUND_PENDING,
            refundReference = "RMB-20261207-0045",
            refundQrPayload = "https://komonbe/sandbox/codi/refund?ref=RMB-20261207-0045&sig=ok",
        )
        val refunded = refundPending.copy(status = BookingStatus.REFUNDED, refundedAt = Instant.now())
        val charge = CodiCharge(
            codiReference = "RMB-20261207-0045",
            qrPayload = "https://komonbe/sandbox/codi/refund?ref=RMB-20261207-0045&sig=ok",
            paymentProvider = "api.pey",
            expiresAt = Instant.now().plusSeconds(600),
        )
        val createRefundQrUseCase = CreateRefundQrUseCase(bookingRepo, codiPort)
        val payRefundByQrUseCase = PayRefundByCodiQrUseCase(bookingRepo, userRepo, codiPort, webhookUseCase)

        coEvery { bookingRepo.findById(45) } returns paid
        coEvery { codiPort.createRefundQrCharge(45, 12, any(), 18.59, any()) } returns charge
        coEvery { bookingRepo.saveRefundOrder(45, "RMB-20261207-0045", charge.qrPayload) } returns refundPending

        val (pendingBooking, refundCharge) = createRefundQrUseCase(bookingId = 45, requesterId = 2)
        assertEquals(BookingStatus.REFUND_PENDING, pendingBooking.status)
        assertEquals("RMB-20261207-0045", refundCharge.codiReference)

        coEvery { userRepo.findById(1) } returns User(1, "Emmanuel", "e@gmail.com", "h", UserRole.DRIVER, fcmToken = "drv_tok")
        coEvery { userRepo.findById(2) } returns User(2, "Ana López", "a@gmail.com", "h", UserRole.PASSENGER, fcmToken = "pax_tok")
        every { codiPort.verifySandboxSignature("RMB-20261207-0045", "ok") } returns true
        coEvery { bookingRepo.findByRefundReference("RMB-20261207-0045") } returns refundPending
        coEvery { bookingRepo.markRefunded(45, any(), any()) } returns refunded
        coEvery { pushPort.sendToDevice(any(), any(), any(), any()) } returns true

        val result = payRefundByQrUseCase.payFromDriverScanner(driverId = 1, rawQrPayload = refundCharge.qrPayload)
        assertEquals(BookingStatus.REFUNDED, result.status)
        coVerify(exactly = 1) { pushPort.sendToDevice("pax_tok", any(), any(), match { it["eventType"] == "REFUND_COMPLETED_PASSENGER" }) }
    }
}
