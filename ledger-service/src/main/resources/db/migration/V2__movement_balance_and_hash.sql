-- La idempotencia de un depósito/transferencia necesita la huella de la petición (BANK-117), y el
-- historial necesita el saldo que quedó para no recalcularlo al mostrarlo (mismo patrón de accounts-service).
-- Tabla vacía todavía (ningún entorno tiene datos reales): sin DEFAULT, V1 no se toca.
ALTER TABLE movement ADD COLUMN balance_after NUMERIC(19, 2) NOT NULL;
ALTER TABLE movement ADD COLUMN request_hash VARCHAR(64) NOT NULL;
