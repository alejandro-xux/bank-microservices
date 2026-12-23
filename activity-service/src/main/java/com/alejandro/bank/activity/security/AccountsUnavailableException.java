package com.alejandro.bank.activity.security;

// 503: accounts-service no respondió, tardó demasiado o devolvió un error propio. Sin su respuesta no se puede saber si
// la cuenta es del cliente, y la actividad no se muestra
public class AccountsUnavailableException extends RuntimeException {

    private static final String MESSAGE = "No se pudo verificar la cuenta con accounts-service";

    public AccountsUnavailableException(int status) {
        super(MESSAGE + " (respondió " + status + ")");
    }

    public AccountsUnavailableException(Throwable cause) {
        super(MESSAGE, cause);
    }
}
