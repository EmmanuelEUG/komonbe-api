package com.upchiapas.komonbe.infrastructure.inbound.http.routes

import com.upchiapas.komonbe.application.routes.GetDriverRoutesUseCase
import com.upchiapas.komonbe.application.routes.GetRouteDetailsUseCase
import com.upchiapas.komonbe.application.routes.PreviewRouteUseCase
import com.upchiapas.komonbe.application.routes.PublishRouteUseCase
import com.upchiapas.komonbe.application.routes.RequestRouteRefundsUseCase
import com.upchiapas.komonbe.application.routes.SearchRoutesUseCase
import com.upchiapas.komonbe.application.routes.UpdateRouteStatusUseCase
import com.upchiapas.komonbe.domain.exception.ValidationException
import com.upchiapas.komonbe.domain.model.GeoPoint
import com.upchiapas.komonbe.domain.model.GeoSearchFilter
import com.upchiapas.komonbe.domain.model.RouteStatus
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.CreateRouteRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.RoutePreviewRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.dto.UpdateRouteStatusRequestDto
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.parseIsoInstant
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.parseRouteStatus
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toCommand
import com.upchiapas.komonbe.infrastructure.inbound.http.mapper.toResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * Registers JWT-authenticated carpool route management and PostGIS spatial search endpoints.
 */
fun Route.tripRoutes(
    previewRoute: PreviewRouteUseCase,
    publishRoute: PublishRouteUseCase,
    getDriverRoutes: GetDriverRoutesUseCase,
    updateRouteStatus: UpdateRouteStatusUseCase,
    requestRouteRefunds: RequestRouteRefundsUseCase,
    searchRoutes: SearchRoutesUseCase,
    getRouteDetails: GetRouteDetailsUseCase,
) {
    route("/api/v1/routes") {
        post("/preview") {
            val request = call.receive<RoutePreviewRequestDto>()
            val preview = previewRoute(
                driverId = call.userId(),
                origin = GeoPoint(request.originLat, request.originLng),
                destination = GeoPoint(request.destinationLat, request.destinationLng),
                waypoints = request.waypoints.map { GeoPoint(it.lat, it.lng) },
            )
            call.respond(HttpStatusCode.OK, preview.toResponse())
        }

        post {
            val request = call.receive<CreateRouteRequestDto>()
            val created = publishRoute(request.toCommand(call.userId()))
            call.respond(HttpStatusCode.Created, created.toResponse())
        }

        get("/driver/active") {
            val routes = getDriverRoutes(call.userId())
            call.respond(HttpStatusCode.OK, routes.map { it.toResponse() })
        }

        get("/search") {
            val originLat = call.requireDoubleQuery("originLat")
            val originLng = call.requireDoubleQuery("originLng")
            val destLat = call.requireDoubleQuery("destLat")
            val destLng = call.requireDoubleQuery("destLng")
            val desiredArrivalRaw = call.requireStringQuery("desiredArrivalTime")

            val maxWalkMeters = call.request.queryParameters["maxWalkMeters"]?.let { raw ->
                raw.toIntOrNull()
                    ?: throw ValidationException("Parámetro 'maxWalkMeters' debe ser un entero")
            } ?: 500

            val seats = call.request.queryParameters["seats"]?.let { raw ->
                raw.toIntOrNull()
                    ?: throw ValidationException("Parámetro 'seats' debe ser un entero")
            } ?: 1

            val filter = GeoSearchFilter(
                origin = GeoPoint(originLat, originLng),
                destination = GeoPoint(destLat, destLng),
                desiredArrivalTime = parseIsoInstant(desiredArrivalRaw, "desiredArrivalTime"),
                maxWalkMeters = maxWalkMeters,
                requestedSeats = seats,
            )

            val matches = searchRoutes(call.userId(), filter)
            call.respond(HttpStatusCode.OK, matches.map { it.toResponse() })
        }

        get("/{routeId}") {
            val routeId = call.requireIntPathParam("routeId")
            val route = getRouteDetails(routeId)
            call.respond(HttpStatusCode.OK, route.toResponse())
        }

        patch("/{routeId}/status") {
            val routeId = call.requireIntPathParam("routeId")
            val request = call.receive<UpdateRouteStatusRequestDto>()
            val updated = updateRouteStatus(
                routeId = routeId,
                driverId = call.userId(),
                targetStatus = parseRouteStatus(request.status),
            )
            call.respond(HttpStatusCode.OK, updated.toResponse())
        }

        post("/{routeId}/request-refunds") {
            val routeId = call.requireIntPathParam("routeId")
            val updatedRoute = requestRouteRefunds(
                routeId = routeId,
                driverId = call.userId(),
            )
            call.respond(HttpStatusCode.OK, updatedRoute.toResponse())
        }

        delete("/{routeId}") {
            val routeId = call.requireIntPathParam("routeId")
            val cancelled = updateRouteStatus(
                routeId = routeId,
                driverId = call.userId(),
                targetStatus = RouteStatus.CANCELLED,
            )
            call.respond(HttpStatusCode.OK, cancelled.toResponse())
        }
    }
}
