-- activity-service (BANK-125): la moneda del monto y la transferencia a la que pertenece cada fila. Un monto sin moneda no
-- sirve en un banco, y transfer_id une el aviso de fraude con su transferencia (TRANSFER_OUT/IN, TRANSFER_FAILED y
-- FRAUD_ALERT de la misma transferencia comparten transfer_id). Migración nueva y no un cambio de la V1: Flyway rechaza
-- una migración que ya se aplicó y cambió. La tabla todavía no tiene filas (los consumidores llegan con este ticket),
-- así que las dos columnas nacen NOT NULL sin valor por defecto
ALTER TABLE activity_event
    ADD COLUMN currency    CHAR(3) NOT NULL,
    ADD COLUMN transfer_id UUID    NOT NULL;

-- El monto siempre viene en los tres eventos (BANK-125): la V1 lo dejó opcional por si algún evento no lo traía
ALTER TABLE activity_event ALTER COLUMN amount SET NOT NULL;
