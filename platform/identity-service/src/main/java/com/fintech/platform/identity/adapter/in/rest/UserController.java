package com.fintech.platform.identity.adapter.in.rest;

import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.MeResponse;
import com.fintech.platform.identity.application.port.in.UserQueries;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/users")
class UserController {

    private final UserQueries userQueries;

    UserController(UserQueries userQueries) {
        this.userQueries = userQueries;
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        return MeResponse.from(userQueries.me(UUID.fromString(jwt.getSubject())));
    }
}
