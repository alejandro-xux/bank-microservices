package com.alejandro.bank.activity.web;

import com.alejandro.bank.activity.security.AccountAccess;
import io.quarkus.security.identity.CurrentIdentityAssociation;
import io.smallrye.mutiny.Uni;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

// La regla del dueño para GET /activity/stream, ANTES de entrar al método (BANK-127). En un endpoint SSE, Quarkus envía
// el 200 y los headers en cuanto se suscribe al Multi: si la verificación fallara dentro del stream, el cliente
// recibiría un stream vacío y no un 403. Aquí, en cambio, el error todavía puede salir como ProblemDetail (ErrorMappers).
// Un filtro reactivo: devuelve Uni y no bloquea; null = seguir al método
public class StreamAccessFilter {

    private final AccountAccess access;
    private final CurrentIdentityAssociation identities;

    StreamAccessFilter(AccountAccess access, CurrentIdentityAssociation identities) {
        this.access = access;
        this.identities = identities;
    }

    @ServerRequestFilter
    public Uni<Response> checkStreamAccess(ContainerRequestContext request) {
        if (!request.getUriInfo().getPath().endsWith("/activity/stream")) {
            return Uni.createFrom().nullItem();
        }
        return identities.getDeferredIdentity().chain(identity -> {
            // Sin token: lo contesta @RolesAllowed con su 401
            if (identity.isAnonymous()) {
                return Uni.createFrom().nullItem();
            }
            String accountId = request.getUriInfo().getQueryParameters().getFirst("accountId");
            return access.checkCanRead(identity, ActivityResource.accountId(accountId)).replaceWith((Response) null);
        });
    }
}
