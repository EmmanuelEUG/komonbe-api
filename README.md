# KomonBe Backend API (Ktor 3 + Arquitectura Hexagonal + PostGIS)

API REST en Kotlin (`JVM 21`) para movilidad colaborativa **KomonBe MVP**:
- **Registro global:** cualquier correo electrónico válido (`@gmail.com`, etc.), sin restricciones institucionales.
- **Búsqueda y prorrateo por subtramo (`PostGIS`):** pasajeros abordan y descienden en cualquier punto intermedio de la ruta pagando proporcionalmente ($6.76\text{ MXN/km} \div (\text{asientos}+1) + 10\%$).
- **Reservas `RESERVED` sin retención previa:** el pasajero aparta asiento gratis y paga al abordar.
- **QR CoDi (`api.pey`) en dispositivo del conductor:** al subir el pasajero, el conductor genera el QR CoDi (`PENDING_PAYMENT`) y tras el webhook se liquida (`PAID`) disparando **notificaciones bilaterales vía Push FCM**.
- **Firebase Cloud Messaging (FCM) y Firebase Realtime Database:** las notificaciones en tiempo real se envían por FCM (`FirebaseAdminPushAdapter`) y el monitoreo GPS en vivo durante `IN_PROGRESS` se coordina mediante Firebase Realtime Database (`live_routes/{routeId}`).
- **WebSocket (`/ws/komonbe`) — Por implementar / Deshabilitado:** la implementación previa de WebSocket (`WebSocketsConfig`, `KtorWebSocketHub`, `RealtimeRoutes`) se conserva desacoplada en el repositorio como módulo *"por implementar"* (`webSocketEnabled = false` en `/health`).

---

## 1. Requisitos e inicio rápido local (sin Docker)

Requisitos: **JDK 21**, `curl` y opcionalmente PostgreSQL + PostGIS.

### Arrancar el servidor Ktor directamente
Opción recomendada (detecta JDK 21 y carga `.env` si existe):
```bash
./run-local.sh
```

O manualmente con `./gradlew`:
```bash
./gradlew run --no-daemon
```

> **Modo `STORAGE_MODE=auto`:** si no detecta PostgreSQL activo en `localhost:5432`, el servidor arranca automáticamente en **modo memoria geoespacial** (`GeoSpatialMath` + `Mutex` ACID) para probar todos los endpoints al instante.

---

## 2. Verificar que funciona (Pruebas)

### A) Pruebas automatizadas unitarias + End-to-End Ktor
```bash
./gradlew test --no-daemon
```

### B) Probar toda la API en vivo con el script `curl`
Con el servidor corriendo en una terminal (`./run-local.sh`), abre otra terminal y ejecuta:
```bash
./scripts/test-api.sh
```
Ejecuta de principio a fin: `health` -> registro conductor + pasajero -> tokens FCM -> publicación de ruta -> búsqueda de subtramo -> reserva `RESERVED` -> inicio de viaje -> QR CoDi -> webhook `PAID` + Push bilateral -> verificación de estado.

### C) Swagger UI y Postman
- **Swagger UI:** `http://localhost:8080/swagger`
- **Salud del servidor:** `http://localhost:8080/health`
- **Postman:** importa [postman/KomonBe_MVP.postman_collection.json](./postman/KomonBe_MVP.postman_collection.json).

---

## 3. Ejecución con PostgreSQL + PostGIS (Docker)

```bash
cp .env.example .env   # coloca aquí tus secretos y llaves de Google Maps, api.pey y Firebase
docker compose up -d --build
```
El archivo [db/init/01-schema.sql](./db/init/01-schema.sql) crea automáticamente PostGIS, tablas e índice `GIST` espacial, y la API corre conectada a PostgreSQL (`STORAGE_MODE=postgres`).
