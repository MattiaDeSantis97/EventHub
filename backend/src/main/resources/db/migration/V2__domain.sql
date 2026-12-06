-- V2: EventHub domain schema.

CREATE TABLE roles (
    id   BIGSERIAL PRIMARY KEY,
    name VARCHAR(20) NOT NULL UNIQUE
);

INSERT INTO roles (name) VALUES ('USER'), ('ORGANIZER'), ('ADMIN');

CREATE TABLE users (
    id                 BIGSERIAL PRIMARY KEY,
    email              VARCHAR(255) NOT NULL UNIQUE,
    password_hash      VARCHAR(255) NOT NULL,
    first_name         VARCHAR(100) NOT NULL,
    last_name          VARCHAR(100) NOT NULL,
    phone              VARCHAR(30),
    birth_date         DATE,
    city               VARCHAR(100),
    bio                TEXT,
    profile_image_path VARCHAR(500),
    registered_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    enabled            BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_id BIGINT NOT NULL REFERENCES roles (id),
    PRIMARY KEY (user_id, role_id)
);
CREATE INDEX idx_user_roles_role ON user_roles (role_id);

CREATE TABLE venues (
    id        BIGSERIAL PRIMARY KEY,
    name      VARCHAR(200) NOT NULL,
    address   VARCHAR(300) NOT NULL,
    city      VARCHAR(100) NOT NULL,
    country   VARCHAR(100) NOT NULL,
    latitude  DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90),
    longitude DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180),
    capacity  INTEGER CHECK (capacity > 0)
);
CREATE INDEX idx_venues_city ON venues (city);

CREATE TABLE categories (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(100) NOT NULL UNIQUE,
    description TEXT
);

CREATE TABLE events (
    id           BIGSERIAL PRIMARY KEY,
    dtype        VARCHAR(31)    NOT NULL,
    title        VARCHAR(200)   NOT NULL,
    description  TEXT,
    start_at     TIMESTAMPTZ    NOT NULL,
    end_at       TIMESTAMPTZ    NOT NULL,
    status       VARCHAR(20)    NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'CANCELLED')),
    base_price   NUMERIC(10, 2) NOT NULL CHECK (base_price >= 0),
    currency     VARCHAR(3)     NOT NULL DEFAULT 'EUR',
    venue_id     BIGINT         NOT NULL REFERENCES venues (id),
    category_id  BIGINT         NOT NULL REFERENCES categories (id),
    organizer_id BIGINT         NOT NULL REFERENCES users (id),
    created_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CHECK (end_at > start_at)
);
CREATE INDEX idx_events_venue ON events (venue_id);
CREATE INDEX idx_events_category ON events (category_id);
CREATE INDEX idx_events_organizer ON events (organizer_id);
CREATE INDEX idx_events_start_at ON events (start_at);
CREATE INDEX idx_events_status ON events (status);

CREATE TABLE concerts (
    event_id BIGINT PRIMARY KEY REFERENCES events (id) ON DELETE CASCADE,
    artist   VARCHAR(200) NOT NULL,
    genre    VARCHAR(100)
);

CREATE TABLE conferences (
    event_id BIGINT PRIMARY KEY REFERENCES events (id) ON DELETE CASCADE,
    speakers TEXT,
    agenda   TEXT
);

CREATE TABLE ticket_types (
    id             BIGSERIAL PRIMARY KEY,
    event_id       BIGINT         NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    name           VARCHAR(100)   NOT NULL,
    price          NUMERIC(10, 2) NOT NULL CHECK (price >= 0),
    quantity_total INTEGER        NOT NULL CHECK (quantity_total > 0),
    quantity_sold  INTEGER        NOT NULL DEFAULT 0
        CHECK (quantity_sold >= 0),
    CHECK (quantity_sold <= quantity_total),
    UNIQUE (event_id, name)
);

CREATE TABLE orders (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT         NOT NULL REFERENCES users (id),
    status     VARCHAR(20)    NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PAID', 'CANCELLED')),
    total      NUMERIC(10, 2) NOT NULL CHECK (total >= 0),
    currency   VARCHAR(3)     NOT NULL DEFAULT 'EUR',
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_orders_user ON orders (user_id);

CREATE TABLE tickets (
    id             BIGSERIAL PRIMARY KEY,
    order_id       BIGINT       NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    ticket_type_id BIGINT       NOT NULL REFERENCES ticket_types (id),
    code           VARCHAR(64)  NOT NULL UNIQUE,
    holder_name    VARCHAR(200) NOT NULL
);
CREATE INDEX idx_tickets_order ON tickets (order_id);
CREATE INDEX idx_tickets_ticket_type ON tickets (ticket_type_id);

CREATE TABLE reviews (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    event_id   BIGINT      NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    rating     INTEGER     NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment    TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, event_id)
);
CREATE INDEX idx_reviews_event ON reviews (event_id);
-- reviews(user_id) covered by the unique (user_id, event_id) index; ticket_types(event_id) by unique (event_id, name).
