-- BeatBase: relationales Referenzmodell
-- IDs per SEQUENCE (nicht IDENTITY!): Hibernate holt mit allocationSize = 1000 gleich einen
-- ganzen ID-Block und kann deshalb JDBC-Batching verwenden. Mit IDENTITY müsste Hibernate jede
-- Zeile einzeln einfügen, um die generierte ID zu erfahren, und Batching wäre abgeschaltet.

CREATE SEQUENCE app_user_seq START WITH 1 INCREMENT BY 1000;
CREATE SEQUENCE artist_seq   START WITH 1 INCREMENT BY 1000;
CREATE SEQUENCE track_seq    START WITH 1 INCREMENT BY 1000;
CREATE SEQUENCE playlist_seq START WITH 1 INCREMENT BY 1000;

-- "user" ist in PostgreSQL ein reserviertes Wort, daher app_user
CREATE TABLE app_user
(
    id         BIGINT PRIMARY KEY,
    username   VARCHAR(100) NOT NULL UNIQUE,
    email      VARCHAR(255) NOT NULL,
    country    VARCHAR(2)   NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL
);

CREATE TABLE artist
(
    id      BIGINT PRIMARY KEY,
    name    VARCHAR(200) NOT NULL UNIQUE,
    genre   VARCHAR(100) NOT NULL,
    country VARCHAR(2)   NOT NULL
);

CREATE TABLE track
(
    id           BIGINT PRIMARY KEY,
    title        VARCHAR(200) NOT NULL,
    duration_sec INTEGER      NOT NULL CHECK (duration_sec > 0),
    release_year INTEGER      NOT NULL,
    artist_id    BIGINT       NOT NULL REFERENCES artist (id)
);

CREATE TABLE playlist
(
    id          BIGINT PRIMARY KEY,
    name        VARCHAR(200) NOT NULL,
    description TEXT,
    is_public   BOOLEAN      NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    owner_id    BIGINT       NOT NULL REFERENCES app_user (id) ON DELETE CASCADE
);

-- m:n-Auflösung mit Zusatzattributen (position, added_at)
CREATE TABLE playlist_track
(
    playlist_id BIGINT      NOT NULL REFERENCES playlist (id) ON DELETE CASCADE,
    track_id    BIGINT      NOT NULL REFERENCES track (id),
    position    INTEGER     NOT NULL,
    added_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (playlist_id, track_id)
);

-- PostgreSQL legt für Fremdschlüssel KEINE Indizes automatisch an. Ohne diese Indizes
-- wären JOINs und ON DELETE CASCADE sehr langsam.
CREATE INDEX ix_track_artist          ON track (artist_id);
CREATE INDEX ix_playlist_owner        ON playlist (owner_id);
CREATE INDEX ix_playlist_track_track  ON playlist_track (track_id);
