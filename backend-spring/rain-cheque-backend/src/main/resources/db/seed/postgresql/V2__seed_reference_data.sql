-- Local development seed data (ported from src/main/resources/data.sql, H2 -> PostgreSQL).
-- Explicit IDs are used so the foreign keys below are deterministic; sequences are reset at the end.

INSERT INTO users (id, email, password_hash, full_name, role, email_verified, created_at) VALUES
(1, 'admin@raincheque.com', '$2a$12$Zp9xUOw.cLZux/IFw3R3oeg9myr0981hGlhgcRPEIfI3DYyLYC5MO', 'Admin User', 'ADMIN', TRUE, LOCALTIMESTAMP),
(2, 'venue@example.com', '$2a$12$Zp9xUOw.cLZux/IFw3R3oeg9myr0981hGlhgcRPEIfI3DYyLYC5MO', 'Venue Manager', 'VENUE_ADMIN', TRUE, LOCALTIMESTAMP),
(3, 'user@example.com', '$2a$12$Zp9xUOw.cLZux/IFw3R3oeg9myr0981hGlhgcRPEIfI3DYyLYC5MO.', 'John Doe', 'USER', TRUE, LOCALTIMESTAMP);

INSERT INTO venues (id, name, address, city, country, capacity, contact_email, metadata, latitude, longitude) VALUES
(1, 'Grand Theater', '123 Broadway', 'New York', 'USA', 1500, 'contact@grandtheater.com', '{"parking": true, "accessible": true}', 40.7590, -73.9845),
(2, 'City Arena', '456 Sports Blvd', 'Los Angeles', 'USA', 5000, 'info@cityarena.com', '{"parking": true, "foodCourt": true}', 34.0430, -118.2673),
(3, 'Jazz Club', '789 Music Lane', 'Chicago', 'USA', 300, 'bookings@jazzclub.com', '{"ageRestriction": 21, "dinnerService": true}', 41.8781, -87.6298);

INSERT INTO events (id, title, description, short_description, venue_id, start_time, end_time, category, status, is_featured, metadata) VALUES
(1, 'Summer Music Festival', 'A day of amazing live music performances featuring top artists.', 'Live music festival', 1,
    LOCALTIMESTAMP + INTERVAL '30 days', LOCALTIMESTAMP + INTERVAL '30 days 8 hours', 'MUSIC', 'PUBLISHED', TRUE,
    '{"weatherPolicy": "standard", "parkingAvailable": true, "foodAllowed": true}'),
(2, 'Broadway: The Phantom', 'Classic musical performance of The Phantom of the Opera', 'Evening with Phantom', 2,
    LOCALTIMESTAMP + INTERVAL '15 days', LOCALTIMESTAMP + INTERVAL '15 days 3 hours', 'THEATRE', 'PUBLISHED', TRUE,
    '{"weatherPolicy": "indoor", "parkingAvailable": true, "foodAllowed": true}'),
(3, 'Jazz Night', 'Smooth jazz evening with local artists', 'Jazz performances', 3,
    LOCALTIMESTAMP + INTERVAL '7 days', LOCALTIMESTAMP + INTERVAL '7 days 4 hours', 'MUSIC', 'PUBLISHED', FALSE,
    '{"ageRestriction": 21, "weatherPolicy": "standard", "parkingAvailable": false, "foodAllowed": true}');

INSERT INTO ticket_tiers (id, event_id, name, description, price, total_quantity, remaining_quantity, max_per_user, is_active, benefits) VALUES
(1, 1, 'VIP', 'Front row access + drinks', 299.99, 100, 100, 4, TRUE, '["Front rows", "Free drinks", "Meet & greet"]'),
(2, 1, 'General', 'Standard admission', 99.99, 500, 500, 10, TRUE, '["General admission"]'),
(3, 1, 'Early Bird', 'Limited early discount', 79.99, 200, 200, 6, TRUE, '["General admission", "Early entry"]'),
(4, 2, 'Orchestra', 'Best seats in house', 199.99, 150, 150, 6, TRUE, '["Center orchestra", "Program included"]'),
(5, 2, 'Balcony', 'Upper level seating', 89.99, 200, 200, 8, TRUE, '["Balcony seating"]'),
(6, 3, 'General', 'General admission', 45.00, 300, 300, 10, TRUE, '["General admission"]');

INSERT INTO bookings (id, user_id, event_id, ticket_tier_id, status, quantity, total_amount, booking_time) VALUES
(1, 3, 1, 2, 'CONFIRMED', 2, 199.98, LOCALTIMESTAMP - INTERVAL '1 day'),
(2, 1, 3, 6, 'CONFIRMED', 2, 90.00, LOCALTIMESTAMP - INTERVAL '1 day');

INSERT INTO tickets (id, booking_id, ticket_tier_id, ticket_code, qr_secret, price_paid, status) VALUES
(1, 1, 2, 'TICKET001', 'secret123', 99.99, 'ACTIVE'),
(2, 1, 2, 'TICKET002', 'secret456', 99.99, 'ACTIVE'),
(3, 2, 6, 'TKT-ADMIN-0001', 'qr-admin-secret-0001', 45.00, 'ACTIVE'),
(4, 2, 6, 'TKT-ADMIN-0002', 'qr-admin-secret-0002', 45.00, 'ACTIVE');

-- Reset identity sequences after explicit-ID inserts.
SELECT setval(pg_get_serial_sequence('users', 'id'), (SELECT MAX(id) FROM users));
SELECT setval(pg_get_serial_sequence('venues', 'id'), (SELECT MAX(id) FROM venues));
SELECT setval(pg_get_serial_sequence('events', 'id'), (SELECT MAX(id) FROM events));
SELECT setval(pg_get_serial_sequence('ticket_tiers', 'id'), (SELECT MAX(id) FROM ticket_tiers));
SELECT setval(pg_get_serial_sequence('bookings', 'id'), (SELECT MAX(id) FROM bookings));
SELECT setval(pg_get_serial_sequence('tickets', 'id'), (SELECT MAX(id) FROM tickets));
