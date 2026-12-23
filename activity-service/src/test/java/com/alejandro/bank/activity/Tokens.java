package com.alejandro.bank.activity;

import io.smallrye.jwt.build.Jwt;

import java.util.List;

// Tokens firmados con la llave de ActivityTestResource, con la forma de los de Keycloak (issuer, audience bank-api, roles)
public final class Tokens {

    private Tokens() {
    }

    public static String admin() {
        return "Bearer " + Jwt.issuer(ActivityTestResource.ISSUER)
                .audience("bank-api")
                .subject("7b2e9d4c-1a5f-4e8b-b3c6-9f0a2d4e6b02")
                .claim("roles", List.of("ADMIN"))
                .expiresIn(300)
                .sign(ActivityTestResource.KEYS.getPrivate());
    }

    // Un cliente del banco: solo ve sus cuentas (lo decide accounts)
    public static String customer() {
        return "Bearer " + Jwt.issuer(ActivityTestResource.ISSUER)
                .audience("bank-api")
                .subject("3c9a1f2e-5b7d-4e8a-9c0b-1d2e3f4a5b6c")
                .claim("roles", List.of("CUSTOMER"))
                .expiresIn(300)
                .sign(ActivityTestResource.KEYS.getPrivate());
    }

    // Autenticado pero sin un rol del banco
    public static String noRoles() {
        return "Bearer " + Jwt.issuer(ActivityTestResource.ISSUER)
                .audience("bank-api")
                .subject("5d6e7f80-9a1b-4c2d-8e3f-4a5b6c7d8e9f")
                .claim("roles", List.of())
                .expiresIn(300)
                .sign(ActivityTestResource.KEYS.getPrivate());
    }
}
