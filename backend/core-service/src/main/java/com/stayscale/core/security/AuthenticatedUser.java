package com.stayscale.core.security;

/**
 * Immutable authenticated user principal populated by {@link JwtAuthenticationFilter}
 * from a verified Bearer JWT.
 */
public record AuthenticatedUser(
        String id,
        String email,
        String fullName,
        String role
) {}
