package io.github.matheusthoffmann.xadrezweb.dto.user;

import jakarta.validation.constraints.Size;

public record UserRequest(
        @Size(min = 3, message = "Username must have at least 3 characters")
        String username,

        @Size(min = 3, message = "Password must have at least 3 characters")
        String password
) {}
