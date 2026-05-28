package io.github.matheusthoffmann.xadrezweb.dto.auth;

import jakarta.validation.constraints.Size;

public record LoginRequest(
        @Size(min = 3, message = "Username must have at least 3 characters")
        String username,

        @Size(min = 3, message = "Password must have at least 3 characters")
        String password
) {}
