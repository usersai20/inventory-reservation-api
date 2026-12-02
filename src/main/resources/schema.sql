CREATE TABLE IF NOT EXISTS inventory (
    sku VARCHAR(80) PRIMARY KEY,
    available INT NOT NULL CHECK (available >= 0)
);

CREATE TABLE IF NOT EXISTS reservations (
    id VARCHAR(36) PRIMARY KEY,
    sku VARCHAR(80) NOT NULL,
    quantity INT NOT NULL CHECK (quantity > 0),
    status VARCHAR(12) NOT NULL,
    expires_at BIGINT NOT NULL,
    FOREIGN KEY (sku) REFERENCES inventory(sku),
    INDEX reservations_due (status, expires_at)
);
