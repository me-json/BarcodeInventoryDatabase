CREATE TABLE inventory (
    item_barcode VARCHAR(50) PRIMARY KEY,
    container_barcode VARCHAR(50),
    last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
