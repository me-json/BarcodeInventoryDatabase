CREATE TABLE scan_history (
    event_id ${identity} PRIMARY KEY,
    scanned_at VARCHAR(30) NOT NULL,
    scanner_id TEXT NOT NULL,
    transport VARCHAR(16) NOT NULL,
    principal TEXT,
    barcode VARCHAR(50) NOT NULL,
    action VARCHAR(20) NOT NULL,
    previous_container VARCHAR(50),
    new_container VARCHAR(50)
);
CREATE INDEX scan_history_barcode ON scan_history(barcode, event_id);
CREATE INDEX scan_history_station ON scan_history(transport, scanner_id, event_id);
