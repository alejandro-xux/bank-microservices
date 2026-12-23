-- activity-service (E16, BANK-124): la actividad de cada cuenta, armada con los eventos de Kafka (BANK-125). Una
-- transferencia deja una fila por cada cuenta que toca (origen y destino), por eso la clave es (evento, cuenta): Kafka
-- entrega al menos una vez y el mismo evento repetido no suma filas (INSERT ... ON CONFLICT DO NOTHING, spike BANK-123).
-- Sin datos personales: solo ids, tipo, monto y fecha
CREATE TABLE activity_event (
    event_id    UUID          NOT NULL,
    account_id  UUID          NOT NULL,
    event_type  VARCHAR(40)   NOT NULL,
    amount      NUMERIC(19,2),
    occurred_at TIMESTAMPTZ   NOT NULL,
    PRIMARY KEY (event_id, account_id)
);

-- GET /activity (BANK-126): las de una cuenta, de la más reciente a la más antigua
CREATE INDEX activity_event_account_occurred ON activity_event (account_id, occurred_at DESC);
