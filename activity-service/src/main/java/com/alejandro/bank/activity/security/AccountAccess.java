package com.alejandro.bank.activity.security;

import io.quarkus.security.credential.TokenCredential;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.util.UUID;

// Quién puede ver la actividad de una cuenta (BANK-126). activity no sabe de quién es cada cuenta, y no guarda una copia:
// - ADMIN: cualquier cuenta, sin preguntar a nadie;
// - CUSTOMER: se le pregunta a accounts-service con el token del propio usuario. 200 = es suya. 403 o 404 = no lo es
//   (ajena o inexistente dan el mismo 403, como en accounts: no revela qué ids existen). Cualquier otra cosa (caído,
//   lento, 5xx) = 503: no se puede decidir, y nunca se abre la puerta por las dudas
@ApplicationScoped
public class AccountAccess {

    public static final String ADMIN = "ADMIN";
    public static final String CUSTOMER = "CUSTOMER";

    private final SecurityIdentity identity;
    private final AccountsClient accounts;

    AccountAccess(SecurityIdentity identity, @RestClient AccountsClient accounts) {
        this.identity = identity;
        this.accounts = accounts;
    }

    public Uni<Void> checkCanRead(UUID accountId) {
        return checkCanRead(identity, accountId);
    }

    // Con la identidad explícita: el filtro del stream (StreamAccessFilter) la obtiene antes de entrar al método
    public Uni<Void> checkCanRead(SecurityIdentity who, UUID accountId) {
        if (who.hasRole(ADMIN)) {
            return Uni.createFrom().voidItem();
        }
        String token = who.getCredential(TokenCredential.class).getToken();
        return accounts.account(accountId, "Bearer " + token)
                .map(response -> response.getStatus())
                // Por defecto el REST Client convierte un 4xx/5xx en WebApplicationException: se recupera su código
                .onFailure(WebApplicationException.class)
                .recoverWithItem(failure -> ((WebApplicationException) failure).getResponse().getStatus())
                .onFailure().transform(failure -> new AccountsUnavailableException(failure))
                .invoke(AccountAccess::decide)
                .replaceWithVoid();
    }

    private static void decide(int status) {
        switch (status) {
            case 200 -> { }
            case 403, 404 -> throw new AccountAccessDeniedException();
            default -> throw new AccountsUnavailableException(status);
        }
    }
}
