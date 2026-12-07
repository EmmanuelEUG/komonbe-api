CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE IF NOT EXISTS users (
    id SERIAL PRIMARY KEY,
    full_name VARCHAR(120) NOT NULL,
    email VARCHAR(150) UNIQUE NOT NULL,
    password_hash TEXT NOT NULL,
    role VARCHAR(20) NOT NULL CHECK (role IN ('DRIVER', 'PASSENGER')),
    fcm_token TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS vehicles (
    id SERIAL PRIMARY KEY,
    driver_id INT UNIQUE NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    brand VARCHAR(60) NOT NULL,
    model VARCHAR(60) NOT NULL,
    plates VARCHAR(20) NOT NULL,
    passenger_capacity INT NOT NULL CHECK (passenger_capacity BETWEEN 1 AND 4)
);

CREATE TABLE IF NOT EXISTS trip_routes (
    id SERIAL PRIMARY KEY,
    driver_id INT NOT NULL REFERENCES users(id),
    origin_name VARCHAR(180) NOT NULL,
    destination_name VARCHAR(180) NOT NULL,
    route_line GEOMETRY(LineString, 4326) NOT NULL,
    encoded_polyline TEXT NOT NULL,
    distance_meters INT NOT NULL CHECK (distance_meters > 0),
    duration_seconds INT NOT NULL CHECK (duration_seconds > 0),
    departure_time TIMESTAMP WITH TIME ZONE NOT NULL,
    total_seats_offered INT NOT NULL CHECK (total_seats_offered BETWEEN 1 AND 4),
    available_seats INT NOT NULL CHECK (available_seats >= 0),
    driver_contribution NUMERIC(10, 2) NOT NULL,
    service_fee NUMERIC(10, 2) NOT NULL,
    total_seat_price NUMERIC(10, 2) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'FULL', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_trip_routes_geom ON trip_routes USING GIST (route_line);
CREATE INDEX IF NOT EXISTS idx_trip_routes_status_time ON trip_routes (status, departure_time);

CREATE TABLE IF NOT EXISTS bookings (
    id SERIAL PRIMARY KEY,
    route_id INT NOT NULL REFERENCES trip_routes(id),
    passenger_id INT NOT NULL REFERENCES users(id),
    pickup_point GEOMETRY(Point, 4326) NOT NULL,
    dropoff_point GEOMETRY(Point, 4326) NOT NULL,
    pickup_label VARCHAR(180),
    dropoff_label VARCHAR(180),
    sub_distance_meters INT NOT NULL CHECK (sub_distance_meters > 0),
    driver_contribution NUMERIC(10, 2) NOT NULL,
    service_fee NUMERIC(10, 2) NOT NULL,
    codi_reference VARCHAR(64) UNIQUE,
    codi_qr_payload TEXT,
    refund_reference VARCHAR(64) UNIQUE,
    refund_qr_payload TEXT,
    provider_tx_id VARCHAR(120),
    amount NUMERIC(10, 2) NOT NULL,
    status VARCHAR(25) NOT NULL DEFAULT 'RESERVED'
        CHECK (status IN ('RESERVED', 'PENDING_PAYMENT', 'PAID', 'REFUND_PENDING', 'REFUNDED', 'FAILED', 'CANCELLED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    paid_at TIMESTAMP WITH TIME ZONE,
    refunded_at TIMESTAMP WITH TIME ZONE
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_booking_route_passenger
    ON bookings (route_id, passenger_id)
    WHERE status IN ('RESERVED', 'PENDING_PAYMENT', 'PAID', 'REFUND_PENDING');

CREATE INDEX IF NOT EXISTS idx_bookings_route ON bookings (route_id);
CREATE INDEX IF NOT EXISTS idx_bookings_passenger ON bookings (passenger_id);

CREATE TABLE IF NOT EXISTS contact_messages (
    id SERIAL PRIMARY KEY,
    user_id INT REFERENCES users(id) ON DELETE SET NULL,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(150) NOT NULL,
    subject VARCHAR(160) NOT NULL,
    message TEXT NOT NULL,
    category VARCHAR(20) NOT NULL DEFAULT 'SOPORTE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS user_devices (
    id SERIAL PRIMARY KEY,
    user_id INT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_token TEXT NOT NULL,
    platform VARCHAR(30) NOT NULL DEFAULT 'ANDROID',
    device_name VARCHAR(120) NOT NULL DEFAULT 'Android Device',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_user_devices_user ON user_devices (user_id, active);
