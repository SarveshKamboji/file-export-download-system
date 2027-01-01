package com.growfin.export.controller;

import com.growfin.export.api.CurrentUser;
import com.growfin.export.dto.LoginRequest;
import com.growfin.export.dto.LoginResponse;
import com.growfin.export.dto.UserInfoResponse;
import com.growfin.export.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    UserInfoResponse me(@AuthenticationPrincipal Jwt jwt) {
        return new UserInfoResponse(CurrentUser.subject(jwt), CurrentUser.role(jwt));
    }
}
