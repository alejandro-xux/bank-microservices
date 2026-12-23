package com.alejandro.bank.activity.web;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Errores en ProblemDetail (RFC 7807) con los mismos campos, títulos y orden que accounts-service y su versión Quarkus
// (BANK-126): detail, instance, status, title y, si es un parámetro inválido, errors. El cliente lee igual los errores
// de todos los servicios
final class Problems {

    static final String MEDIA_TYPE = "application/problem+json";

    private Problems() {
    }

    static Response of(int status, String title, String detail, UriInfo uri) {
        return Response.status(status).type(MEDIA_TYPE).entity(body(status, title, detail, uri)).build();
    }

    static Response withErrors(int status, String title, String detail, UriInfo uri,
                               List<Map<String, String>> errors) {
        Map<String, Object> body = body(status, title, detail, uri);
        body.put("errors", errors);
        return Response.status(status).type(MEDIA_TYPE).entity(body).build();
    }

    private static Map<String, Object> body(int status, String title, String detail, UriInfo uri) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("detail", detail);
        body.put("instance", "/" + uri.getPath().replaceFirst("^/", ""));
        body.put("status", status);
        body.put("title", title);
        return body;
    }
}
