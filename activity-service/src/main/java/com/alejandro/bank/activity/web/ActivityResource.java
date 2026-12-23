package com.alejandro.bank.activity.web;

import com.alejandro.bank.activity.security.AccountAccess;
import com.alejandro.bank.activity.store.ActivityStore;
import io.smallrye.mutiny.Uni;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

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

    ActivityResource(AccountAccess access, ActivityStore store) {
        this.access = access;
        this.store = store;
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

    private static UUID accountId(String value) {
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
