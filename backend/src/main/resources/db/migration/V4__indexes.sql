-- V4: indexes for the phase 6 queries. Already present from V2 and NOT repeated here:
-- orders(user_id), tickets(order_id), tickets(ticket_type_id), events(venue_id), events(category_id),
-- events(organizer_id), events(start_at), reviews(event_id), venues(city), ticket_types(event_id) via UNIQUE.

-- orders(status, created_at): sales-by-month (status = 'PAID' AND created_at in one year) and trending
-- (status = 'PAID' AND created_at >= now() - 30 days). Equality column first, range column second.
CREATE INDEX idx_orders_status_created ON orders (status, created_at);

-- events(status, start_at): public search and recommendations (status = 'PUBLISHED', ORDER BY start_at),
-- trending (status = 'PUBLISHED' AND start_at > now()).
CREATE INDEX idx_events_status_start ON events (status, start_at);

-- The new index starts with status, so it also serves every "WHERE status = ..." lookup: the old one is redundant.
DROP INDEX idx_events_status;
