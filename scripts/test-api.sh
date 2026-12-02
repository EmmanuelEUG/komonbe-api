#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
DEPARTURE_UTC=$(python3 -c "from datetime import datetime, timezone, timedelta; print((datetime.now(timezone.utc) + timedelta(hours=1)).strftime('%Y-%m-%dT%H:%M:%SZ'))")
ARRIVAL_UTC=$(python3 -c "from datetime import datetime, timezone, timedelta; print((datetime.now(timezone.utc) + timedelta(hours=2)).strftime('%Y-%m-%dT%H:%M:%SZ'))")
TS=$(date +%s)

echo "== 1. Health check =="
curl -sf "$BASE_URL/health" | python3 -m json.tool

echo "== 2. Registrar conductor (cualquier correo) =="
DRIVER_JSON=$(curl -sf -X POST "$BASE_URL/api/v1/auth/register" \
  -H "Content-Type: application/json" \
  -d "{
    \"fullName\": \"Emmanuel Urbina\",
    \"email\": \"conductor_${TS}@gmail.com\",
    \"password\": \"Password123!\",
    \"role\": \"DRIVER\",
    \"vehicle\": {\"brand\": \"Nissan\", \"model\": \"Versa 2022\", \"plates\": \"ABC-${TS}\", \"passengerCapacity\": 4}
  }")
DRIVER_TOKEN=$(echo "$DRIVER_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['accessToken'])")
echo "Conductor JWT obtenido"

echo "== 3. Registrar pasajero (cualquier correo) =="
PASSENGER_JSON=$(curl -sf -X POST "$BASE_URL/api/v1/auth/register" \
  -H "Content-Type: application/json" \
  -d "{
    \"fullName\": \"Ana López\",
    \"email\": \"pasajero_${TS}@gmail.com\",
    \"password\": \"Password123!\",
    \"role\": \"PASSENGER\",
    \"vehicle\": null
  }")
PASSENGER_TOKEN=$(echo "$PASSENGER_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['accessToken'])")
echo "Pasajero JWT obtenido"

echo "== 4. Registrar tokens FCM en ambos dispositivos =="
curl -sf -X PUT "$BASE_URL/api/v1/users/fcm-token" -H "Authorization: Bearer $DRIVER_TOKEN" -H "Content-Type: application/json" -d '{"fcmToken":"fcm_driver_token_demo"}' > /dev/null
curl -sf -X PUT "$BASE_URL/api/v1/users/fcm-token" -H "Authorization: Bearer $PASSENGER_TOKEN" -H "Content-Type: application/json" -d '{"fcmToken":"fcm_passenger_token_demo"}' > /dev/null
echo "Tokens FCM actualizados"

echo "== 5. Publicar ruta Tuxtla -> Suchiapa =="
ROUTE_JSON=$(curl -sf -X POST "$BASE_URL/api/v1/routes" \
  -H "Authorization: Bearer $DRIVER_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"originName\": \"Parque Central, Tuxtla Gutiérrez\",
    \"destinationName\": \"Suchiapa Centro, Chiapas\",
    \"originLat\": 16.7528,
    \"originLng\": -93.1167,
    \"destinationLat\": 16.6156,
    \"destinationLng\": -93.0912,
    \"departureTime\": \"$DEPARTURE_UTC\",
    \"availableSeats\": 4
  }")
echo "$ROUTE_JSON" | python3 -m json.tool
ROUTE_ID=$(echo "$ROUTE_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")

echo "== 6. Pasajero busca subtramo intermedio =="
SEARCH_JSON=$(curl -sf -G "$BASE_URL/api/v1/routes/search" \
  -H "Authorization: Bearer $PASSENGER_TOKEN" \
  --data-urlencode "originLat=16.7300" \
  --data-urlencode "originLng=-93.1125" \
  --data-urlencode "destLat=16.6500" \
  --data-urlencode "destLng=-93.0975" \
  --data-urlencode "desiredArrivalTime=$ARRIVAL_UTC" \
  --data-urlencode "maxWalkMeters=1000" \
  --data-urlencode "seats=1")
echo "$SEARCH_JSON" | python3 -m json.tool

echo "== 7. Pasajero reserva asiento sin pago anticipado (RESERVED) =="
BOOKING_JSON=$(curl -sf -X POST "$BASE_URL/api/v1/bookings" \
  -H "Authorization: Bearer $PASSENGER_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"routeId\": $ROUTE_ID,
    \"pickupLat\": 16.7300,
    \"pickupLng\": -93.1125,
    \"dropoffLat\": 16.6500,
    \"dropoffLng\": -93.0975,
    \"pickupLabel\": \"5a Norte\",
    \"dropoffLabel\": \"Libramiento Sur\"
  }")
echo "$BOOKING_JSON" | python3 -m json.tool
BOOKING_ID=$(echo "$BOOKING_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['bookingId'])")

echo "== 8. Conductor inicia viaje =="
curl -sf -X PATCH "$BASE_URL/api/v1/routes/$ROUTE_ID/status" \
  -H "Authorization: Bearer $DRIVER_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"status":"IN_PROGRESS"}' | python3 -m json.tool

echo "== 9. Conductor genera QR CoDi al abordar pasajero =="
CODI_JSON=$(curl -sf -X POST "$BASE_URL/api/v1/bookings/$BOOKING_ID/codi-order" \
  -H "Authorization: Bearer $DRIVER_TOKEN")
echo "$CODI_JSON" | python3 -m json.tool
CODI_REF=$(echo "$CODI_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['codiReference'])")

echo "== 10. Webhook api.pey liquida pago y envía Push bilateral =="
curl -sf -X POST "$BASE_URL/api/v1/payments/codi-webhook" \
  -H "Content-Type: application/json" \
  -d "{\"codiReference\":\"$CODI_REF\",\"paymentStatus\":\"PAID\",\"providerTransactionId\":\"PEY_TX_${TS}\"}" | python3 -m json.tool

echo "== 11. Verificación manual de estado final =="
curl -sf "$BASE_URL/api/v1/bookings/$BOOKING_ID/payment-status" \
  -H "Authorization: Bearer $PASSENGER_TOKEN" | python3 -m json.tool
