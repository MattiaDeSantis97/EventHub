-- V3: price paid for each ticket, copied from the ticket type at purchase time.
-- The organizer can change the ticket type price later: revenue must use what the buyer really paid.
ALTER TABLE tickets ADD COLUMN price NUMERIC(10, 2) NOT NULL DEFAULT 0 CHECK (price >= 0);
