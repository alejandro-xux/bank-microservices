package com.alejandro.bank.activity.security;

import io.smallrye.mutiny.Uni;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import java.util.UUID;

// accounts-service visto desde activity (BANK-126): solo para saber si la cuenta es del que pregunta. accounts aplica su
// propia regla del dueño (AccountAccessPolicy) con el MISMO token del usuario: la regla vive en un solo lugar.
// Reactivo: devuelve Uni y no ocupa un hilo mientras espera. Interesa solo el código de estado, no el cuerpo
@RegisterRestClient(configKey = "accounts")
@Path("/accounts")
public interface AccountsClient {

    @GET
    @Path("/{id}")
    Uni<Response> account(@PathParam("id") UUID id, @HeaderParam(HttpHeaders.AUTHORIZATION) String authorization);
}
