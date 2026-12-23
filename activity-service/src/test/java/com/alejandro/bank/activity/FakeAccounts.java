package com.alejandro.bank.activity;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

// accounts-service de mentira para las pruebas de GET /activity (BANK-126): un servidor HTTP de Vert.x (ya viene con
// Quarkus, sin agregar WireMock) que contesta GET /accounts/{id} con el código que la prueba le diga y anota el header
// Authorization que recibió. Sin código fijado, 403: como accounts con una cuenta ajena
public final class FakeAccounts {

    private static final Map<UUID, Integer> STATUS = new ConcurrentHashMap<>();
    private static final List<Call> CALLS = new CopyOnWriteArrayList<>();
    private static Vertx vertx;
    private static HttpServer server;

    public record Call(UUID accountId, String authorization) {
    }

    private FakeAccounts() {
    }

    // Devuelve la URL base
    static String start() {
        vertx = Vertx.vertx();
        try {
            server = vertx.createHttpServer()
                    .requestHandler(request -> {
                        String[] parts = request.path().split("/");
                        UUID id = UUID.fromString(parts[parts.length - 1]);
                        CALLS.add(new Call(id, request.getHeader("Authorization")));
                        int status = STATUS.getOrDefault(id, 403);
                        // -1 = accounts no contesta: deja la petición colgada hasta el tope del cliente
                        if (status != -1) {
                            request.response().setStatusCode(status).putHeader("Content-Type", "application/json")
                                    .end("{}");
                        }
                    })
                    .listen(0).toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("No arrancó el accounts de pruebas", e);
        }
        return "http://localhost:" + server.actualPort();
    }

    static void stop() {
        vertx.close();
    }

    public static void respond(UUID accountId, int status) {
        STATUS.put(accountId, status);
    }

    public static void hang(UUID accountId) {
        STATUS.put(accountId, -1);
    }

    public static List<Call> callsFor(UUID accountId) {
        return CALLS.stream().filter(call -> call.accountId().equals(accountId)).toList();
    }
}
