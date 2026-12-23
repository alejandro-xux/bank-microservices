package com.alejandro.bank.activity.web;

import com.alejandro.bank.activity.live.ActivityFeed;
import com.alejandro.bank.activity.security.AccountAccess;
import com.alejandro.bank.activity.store.ActivityStore;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.sse.OutboundSseEvent;
import jakarta.ws.rs.sse.Sse;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

// GET /activity (BANK-126): la actividad de una cuenta, paginada, de la más reciente a la más antigua. Reactivo: el
// método devuelve Uni y corre en el event loop. Primero quién puede verla (AccountAccess, que para un CUSTOMER le
// pregunta a accounts) y solo después la base: una cuenta ajena no llega a consultar nada.
// Los parámetros llegan como texto y se validan aquí, como en /accounts/{id}/movements de accounts-service-quarkus:
// así cada error sale como 400 ProblemDetail con su campo, y no como un 404 genérico de JAX-RS
@Path("/activity")
@Produces(MediaType.APPLICATION_JSON)
public class ActivityResource {

    static final int MAX_SIZE = 50;
    private static final Pattern UUID_FORMAT =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final AccountAccess access;
    private final ActivityStore store;
    private final ActivityFeed feed;
    private final SecurityIdentity identity;
    private final Duration heartbeat;

    ActivityResource(AccountAccess access, ActivityStore store, ActivityFeed feed, SecurityIdentity identity,
                     @ConfigProperty(name = "activity.stream.heartbeat", defaultValue = "15s") Duration heartbeat) {
        this.access = access;
        this.store = store;
        this.feed = feed;
        this.identity = identity;
        this.heartbeat = heartbeat;
    }

    @GET
    @RolesAllowed({AccountAccess.ADMIN, AccountAccess.CUSTOMER})
    public Uni<ActivityPageResponse> activity(@QueryParam("accountId") String accountId,
                                              @QueryParam("page") @DefaultValue("0") String page,
                                              @QueryParam("size") @DefaultValue("20") String size) {
        UUID account = accountId(accountId);
        int pageNumber = integer(page, "page");
        int pageSize = integer(size, "size");
        if (pageNumber < 0) {
            throw new InvalidParametersException("page", "debe ser 0 o mayor");
        }
        if (pageSize < 1) {
            throw new InvalidParametersException("size", "debe ser al menos 1");
        }
        if (pageSize > MAX_SIZE) {
            throw new InvalidParametersException("size", "debe ser como máximo " + MAX_SIZE);
        }
        return access.checkCanRead(account)
                .chain(() -> store.page(account, pageNumber, pageSize))
                .map(ActivityPageResponse::from);
    }

    // GET /activity/stream (BANK-127): la actividad de una cuenta EN VIVO por Server-Sent Events, desde que se abre (el
    // histórico está en GET /activity). La misma seguridad que GET /activity, pero revisada en StreamAccessFilter antes
    // de llegar aquí: si la cuenta no es suya, 403 y el stream no se abre. Cada evento sale como "event: activity" con una línea en JSON; cada 15 s, un comentario ": ping" para
    // que el gateway y los proxies no corten la conexión ociosa.
    // El stream se cierra cuando vence el token: con un token de 5 minutos, nadie sigue recibiendo eventos con un token
    // vencido. El cliente se reconecta con uno nuevo, y la regla del dueño se vuelve a revisar.
    // Cuando el cliente se desconecta, Quarkus cancela su Multi: deja de recibir del BroadcastProcessor y el ping se
    // detiene, sin afectar a los demás
    @GET
    @Path("/stream")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RolesAllowed({AccountAccess.ADMIN, AccountAccess.CUSTOMER})
    public Multi<OutboundSseEvent> stream(@QueryParam("accountId") String accountId, @Context Sse sse) {
        UUID account = accountId(accountId);
        Multi<OutboundSseEvent> events = feed.forAccount(account)
                .map(item -> sse.newEventBuilder().name("activity").mediaType(MediaType.APPLICATION_JSON_TYPE)
                        .data(ActivityPageResponse.Line.class, ActivityPageResponse.Line.from(item)).build());
        Multi<OutboundSseEvent> pings = Multi.createFrom().ticks().every(heartbeat)
                .map(tick -> sse.newEventBuilder().comment("ping").build());
        return Multi.createBy().merging().streams(events, pings).select().first(untilTokenExpires());
    }

    private Duration untilTokenExpires() {
        if (identity.getPrincipal() instanceof JsonWebToken token && token.getExpirationTime() > 0) {
            Duration left = Duration.between(Instant.now(), Instant.ofEpochSecond(token.getExpirationTime()));
            return left.isNegative() ? Duration.ZERO : left;
        }
        return Duration.ZERO;
    }

    static UUID accountId(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidParametersException("accountId", "es obligatorio");
        }
        if (!UUID_FORMAT.matcher(value).matches()) {
            throw new InvalidParametersException("accountId", "debe ser un UUID");
        }
        return UUID.fromString(value);
    }

    private static int integer(String value, String parameter) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new InvalidParametersException(parameter, "debe ser un número entero");
        }
    }
}
