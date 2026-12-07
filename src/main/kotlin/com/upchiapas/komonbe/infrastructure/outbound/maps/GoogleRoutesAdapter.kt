package com.upchiapas.komonbe.infrastructure.outbound.maps

import com.upchiapas.komonbe.domain.exception.ExternalGatewayException
import com.upchiapas.komonbe.domain.model.ComputedPolyline
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.port.RoutingProviderPort
import com.upchiapas.komonbe.domain.service.GeoSpatialMath
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
private data class GoogleComputeRoutesRequest(
    val origin: GoogleWaypoint,
    val destination: GoogleWaypoint,
    val intermediates: List<GoogleWaypoint> = emptyList(),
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

@Serializable
private data class OsrmRouteResponse(
    val code: String = "",
    val routes: List<OsrmRouteItem> = emptyList(),
)

@Serializable
private data class OsrmRouteItem(
    val distance: Double = 0.0,
    val duration: Double = 0.0,
    val geometry: String = "",
)

/**
 * Outbound routing adapter:
 * - Uses Google Routes API v2 when `GOOGLE_MAPS_SERVER_KEY` is configured.
 * - Otherwise computes real shortest road trajectories over OpenStreetMap via OSRM
 *   (including intermediate driver waypoints in order), falling back cleanly to segmented
 *   geodesic interpolation only if external routing is unreachable.
 */
class GoogleRoutesAdapter(
    private val httpClient: HttpClient,
    private val apiKey: String,
    private val osrmBaseUrl: String = "https://router.project-osrm.org",
) : RoutingProviderPort {
    private val logger = LoggerFactory.getLogger(GoogleRoutesAdapter::class.java)

    override suspend fun computeRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        waypoints: List<GeoPoint>,
    ): ComputedPolyline {
        if (apiKey.isNotBlank()) {
            return computeGoogleRoute(origin, destination, waypoints)
        }

        val osrmResult = runCatching { computeOsrmRoute(origin, destination, waypoints) }
            .onFailure { ex ->
                logger.warn("OSRM no disponible ({}); usando fallback segmentado local", ex.message)
            }
            .getOrNull()

        return osrmResult ?: computeLocalFallback(origin, destination, waypoints)
    }

    private suspend fun computeGoogleRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        waypoints: List<GeoPoint>,
    ): ComputedPolyline {
        val response = try {
            httpClient.post("https://routes.googleapis.com/directions/v2:computeRoutes") {
                contentType(ContentType.Application.Json)
                header("X-Goog-Api-Key", apiKey)
                header("X-Goog-FieldMask", "routes.duration,routes.distanceMeters,routes.polyline.encodedPolyline")
                setBody(
                    GoogleComputeRoutesRequest(
                        origin = GoogleWaypoint(GoogleLocationWrapper(GoogleLatLng(origin.lat, origin.lng))),
                        destination = GoogleWaypoint(GoogleLocationWrapper(GoogleLatLng(destination.lat, destination.lng))),
                        intermediates = waypoints.map { wp ->
                            GoogleWaypoint(GoogleLocationWrapper(GoogleLatLng(wp.lat, wp.lng)))
                        },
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

        val decodedPoints = GeoSpatialMath.decodePolyline(encoded).ifEmpty { listOf(origin) + waypoints + destination }

        return ComputedPolyline(
            encodedPolyline = encoded,
            points = decodedPoints,
            distanceMeters = max(1, firstRoute.distanceMeters),
            durationSeconds = max(60, durationSeconds),
        )
    }

    private suspend fun computeOsrmRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        waypoints: List<GeoPoint>,
    ): ComputedPolyline? {
        val ordered = listOf(origin) + waypoints + destination
        val coordsParam = ordered.joinToString(";") { point ->
            String.format(Locale.US, "%.6f,%.6f", point.lng, point.lat)
        }
        val url = "${osrmBaseUrl.trimEnd('/')}/route/v1/driving/$coordsParam?overview=full&geometries=polyline"

        val response = withTimeout(5_000L) {
            httpClient.get(url)
        }
        if (!response.status.isSuccess()) {
            logger.warn("OSRM respondió con HTTP {}", response.status.value)
            return null
        }

        val payload = response.body<OsrmRouteResponse>()
        if (!payload.code.equals("Ok", ignoreCase = true)) {
            logger.warn("OSRM devolvió código {}", payload.code)
            return null
        }

        val route = payload.routes.firstOrNull() ?: return null
        if (route.geometry.isBlank()) return null

        val decodedPoints = GeoSpatialMath.decodePolyline(route.geometry)
        if (decodedPoints.size < 2) return null

        val distanceMeters = max(100, route.distance.roundToInt())
        val durationSeconds = max(60, route.duration.roundToInt())
        return ComputedPolyline(
            encodedPolyline = route.geometry,
            points = decodedPoints,
            distanceMeters = distanceMeters,
            durationSeconds = durationSeconds,
        )
    }

    private fun computeLocalFallback(
        origin: GeoPoint,
        destination: GeoPoint,
        waypoints: List<GeoPoint>,
    ): ComputedPolyline {
        val orderedStops = listOf(origin) + waypoints + destination
        val points = mutableListOf<GeoPoint>()
        for (i in 0 until orderedStops.lastIndex) {
            val leg = GeoSpatialMath.interpolateLine(orderedStops[i], orderedStops[i + 1], segments = 8)
            if (i > 0 && points.isNotEmpty()) {
                points.addAll(leg.drop(1))
            } else {
                points.addAll(leg)
            }
        }
        val straightMeters = GeoSpatialMath.totalPolylineMeters(points)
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
