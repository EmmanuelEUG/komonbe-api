package com.upchiapas.komonbe.infrastructure.outbound.maps

import com.upchiapas.komonbe.domain.exception.ExternalGatewayException
import com.upchiapas.komonbe.domain.model.ComputedPolyline
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.port.RoutingProviderPort
import com.upchiapas.komonbe.domain.service.GeoSpatialMath
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
private data class GoogleComputeRoutesRequest(
    val origin: GoogleWaypoint,
    val destination: GoogleWaypoint,
    val travelMode: String = "DRIVE",
    val routingPreference: String = "TRAFFIC_AWARE",
)

@Serializable
private data class GoogleWaypoint(
    val location: GoogleLocationWrapper,
)

@Serializable
private data class GoogleLocationWrapper(
    val latLng: GoogleLatLng,
)

@Serializable
private data class GoogleLatLng(
    val latitude: Double,
    val longitude: Double,
)

@Serializable
private data class GoogleComputeRoutesResponse(
    val routes: List<GoogleRouteItem> = emptyList(),
)

@Serializable
private data class GoogleRouteItem(
    val distanceMeters: Int = 0,
    val duration: String = "0s",
    val polyline: GooglePolylineData? = null,
)

@Serializable
private data class GooglePolylineData(
    val encodedPolyline: String = "",
)

/**
 * Outbound adapter invoking Google Routes API v2 when GOOGLE_MAPS_SERVER_KEY is configured,
 * falling back to deterministic geodesic route synthesis for zero-key local execution.
 */
class GoogleRoutesAdapter(
    private val httpClient: HttpClient,
    private val apiKey: String,
) : RoutingProviderPort {
    private val logger = LoggerFactory.getLogger(GoogleRoutesAdapter::class.java)

    override suspend fun computeRoute(origin: GeoPoint, destination: GeoPoint): ComputedPolyline {
        if (apiKey.isBlank()) {
            logger.debug("GOOGLE_MAPS_SERVER_KEY no configurada; calculando polilínea geodésica local")
            return computeLocalFallback(origin, destination)
        }

        val response = try {
            httpClient.post("https://routes.googleapis.com/directions/v2:computeRoutes") {
                contentType(ContentType.Application.Json)
                header("X-Goog-Api-Key", apiKey)
                header("X-Goog-FieldMask", "routes.duration,routes.distanceMeters,routes.polyline.encodedPolyline")
                setBody(
                    GoogleComputeRoutesRequest(
                        origin = GoogleWaypoint(GoogleLocationWrapper(GoogleLatLng(origin.lat, origin.lng))),
                        destination = GoogleWaypoint(GoogleLocationWrapper(GoogleLatLng(destination.lat, destination.lng))),
                    ),
                )
            }
        } catch (ex: Exception) {
            throw ExternalGatewayException("No fue posible consultar Google Routes API: ${ex.message}")
        }

        if (!response.status.isSuccess()) {
            throw ExternalGatewayException("Google Routes API respondió con estado ${response.status.value}")
        }

        val payload = response.body<GoogleComputeRoutesResponse>()
        val firstRoute = payload.routes.firstOrNull()
            ?: throw ExternalGatewayException("Google Routes API no encontró una ruta vehicular válida")

        val encoded = firstRoute.polyline?.encodedPolyline
            ?: throw ExternalGatewayException("Google Routes API no devolvió polilínea")

        val durationSeconds = firstRoute.duration.removeSuffix("s").toIntOrNull()
            ?: max(60, (firstRoute.distanceMeters / 9.7).roundToInt())

        val decodedPoints = GeoSpatialMath.decodePolyline(encoded).ifEmpty { listOf(origin, destination) }

        return ComputedPolyline(
            encodedPolyline = encoded,
            points = decodedPoints,
            distanceMeters = max(1, firstRoute.distanceMeters),
            durationSeconds = max(60, durationSeconds),
        )
    }

    private fun computeLocalFallback(origin: GeoPoint, destination: GeoPoint): ComputedPolyline {
        val points = GeoSpatialMath.interpolateLine(origin, destination, segments = 10)
        val straightMeters = GeoSpatialMath.totalPolylineMeters(points)
        // Urban road tortuosity factor ensures realistic street distance estimates in local tests
        val roadMeters = max(150, (straightMeters * 1.22).roundToInt())
        val durationSeconds = max(120, (roadMeters / 9.5).roundToInt())
        val encoded = GeoSpatialMath.encodePolyline(points)

        return ComputedPolyline(
            encodedPolyline = encoded,
            points = points,
            distanceMeters = roadMeters,
            durationSeconds = durationSeconds,
        )
    }
}
