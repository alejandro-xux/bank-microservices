package com.alejandro.bank.activity.security;

// 403: la cuenta no es del cliente, o no existe (el mismo error para las dos: no revela qué ids existen)
public class AccountAccessDeniedException extends RuntimeException {

    public AccountAccessDeniedException() {
        super("Sin acceso a la cuenta");
    }
}
