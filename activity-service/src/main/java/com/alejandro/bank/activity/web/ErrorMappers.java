package com.alejandro.bank.activity.web;

import com.alejandro.bank.activity.security.AccountAccessDeniedException;
import com.alejandro.bank.activity.security.AccountsUnavailableException;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

// Errores en ProblemDetail con los mismos títulos que accounts (BANK-126). Un Uni que falla llega aquí igual que una
// excepción lanzada: Quarkus REST busca el mapper por el tipo del error
public class ErrorMappers {

    private static final Logger LOG = Logger.getLogger(ErrorMappers.class);

    @ServerExceptionMapper
    public Response invalidParameters(InvalidParametersException ex, UriInfo uri) {
        return Problems.withErrors(400, "Datos inválidos", "La solicitud tiene parámetros inválidos", uri,
                ex.errors());
    }

    // 401 y 403 con el mismo cuerpo que accounts (SecurityProblems). Llegan aquí porque la autenticación no es
    // proactiva (quarkus.http.auth.proactive=false, spike BANK-98)
    @ServerExceptionMapper({UnauthorizedException.class, AuthenticationFailedException.class})
    public Response unauthorized(UriInfo uri) {
        Response problem = Problems.of(401, "No autenticado", "Falta el token o no es válido", uri);
        return Response.fromResponse(problem).header("WWW-Authenticate", "Bearer").build();
    }

    // Sin el rol (ForbiddenException de @RolesAllowed) o con una cuenta ajena: el mismo 403
    @ServerExceptionMapper({ForbiddenException.class, AccountAccessDeniedException.class})
    public Response forbidden(UriInfo uri) {
        return Problems.of(403, "Acceso denegado", "No tiene permiso para acceder a este recurso", uri);
    }

    // El detalle técnico (qué respondió accounts) va al log, no al cliente
    @ServerExceptionMapper
    public Response accountsUnavailable(AccountsUnavailableException ex, UriInfo uri) {
        LOG.warn(ex.getMessage(), ex.getCause());
        return Problems.of(503, "Servicio no disponible", "No se pudo verificar la cuenta, intenta más tarde", uri);
    }
}
