package com.alejandro.bank.activity.web;

import java.util.List;
import java.util.Map;

// 400: un parámetro de la URL falta o no cumple su regla, con el error por campo como en accounts-service
class InvalidParametersException extends RuntimeException {

    private final transient List<Map<String, String>> errors;

    InvalidParametersException(String field, String message) {
        super("Parámetro " + field + " inválido");
        this.errors = List.of(Map.of("field", field, "message", message));
    }

    List<Map<String, String>> errors() {
        return errors;
    }
}
