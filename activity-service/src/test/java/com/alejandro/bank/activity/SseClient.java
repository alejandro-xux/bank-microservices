package com.alejandro.bank.activity;

import io.vertx.core.json.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.awaitility.Awaitility.await;

// Un cliente de Server-Sent Events para las pruebas de GET /activity/stream (BANK-127), con el HttpClient del JDK: lee el
// stream línea por línea en otro hilo y anota los eventos (las líneas "data:"), los pings (": ping") y si el servidor
// cerró. close() corta la conexión, como un navegador que cierra la pestaña
final class SseClient implements AutoCloseable {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final List<JsonObject> events = new CopyOnWriteArrayList<>();
    private final AtomicInteger pings = new AtomicInteger();
    private final AtomicBoolean ended = new AtomicBoolean();
    private final int status;
    private final Stream<String> lines;

    private SseClient(HttpResponse<Stream<String>> response) {
        this.status = response.statusCode();
        this.lines = response.body();
        Thread reader = new Thread(() -> {
            try {
                lines.forEach(line -> {
                    if (line.startsWith("data:")) {
                        events.add(new JsonObject(line.substring(5).trim()));
                    } else if (line.startsWith(":")) {
                        pings.incrementAndGet();
                    }
                });
            } catch (RuntimeException closed) {
                // close() desde la prueba: la lectura termina con error, y es lo esperado
            } finally {
                ended.set(true);
            }
        });
        reader.setDaemon(true);
        reader.start();
    }

    static SseClient open(URI base, String accountId, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(base.resolve("/activity/stream?accountId=" + accountId))
                .header("Accept", "text/event-stream");
        if (token != null) {
            request.header("Authorization", token);
        }
        HttpResponse<Stream<String>> response = HTTP.sendAsync(request.GET().build(),
                HttpResponse.BodyHandlers.ofLines()).get(10, TimeUnit.SECONDS);
        return new SseClient(response);
    }

    int status() {
        return status;
    }

    // El primer ping llega cuando el stream ya está armado (seguridad revisada y suscrito a los avisos): recién ahí se
    // puede publicar y esperar que el evento llegue
    SseClient awaitReady() {
        await().atMost(Duration.ofSeconds(10)).until(() -> pings.get() > 0);
        return this;
    }

    List<JsonObject> events() {
        return events;
    }

    List<String> eventIds() {
        return events.stream().map(event -> event.getString("eventId")).toList();
    }

    boolean ended() {
        return ended.get();
    }

    @Override
    public void close() {
        lines.close();
    }
}
