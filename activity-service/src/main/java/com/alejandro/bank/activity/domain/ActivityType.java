package com.alejandro.bank.activity.domain;

// Lo que le pasó a una cuenta (BANK-125). Se guarda por nombre en activity_event.event_type (VARCHAR(40)): renombrar uno
// es una migración de datos, no un cambio de código
public enum ActivityType {

    // Salió dinero de la cuenta (TransferCompleted, cuenta origen)
    TRANSFER_OUT,
    // Entró dinero a la cuenta (TransferCompleted, cuenta destino)
    TRANSFER_IN,
    // Una transferencia desde la cuenta no se completó (TransferFailed, solo la cuenta origen: la destino no se enteró)
    TRANSFER_FAILED,
    // fraud-service marcó como sospechosa una transferencia desde la cuenta (FraudSuspected, solo la cuenta origen: la
    // destino no debe ver una alerta sobre la transferencia de otra persona)
    FRAUD_ALERT
}
