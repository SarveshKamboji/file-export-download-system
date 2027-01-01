package com.growfin.export.controller;

import com.growfin.export.api.CurrentUser;
import com.growfin.export.dto.CreateUserRequest;
import com.growfin.export.dto.UserResponse;
import com.growfin.export.service.UserManagementService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserManagementService service;

    public UserController(UserManagementService service) {
        this.service = service;
    }

    @GetMapping
    List<UserResponse> list() {
        return service.listUsers();
    }

    @PostMapping
    ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        UserResponse created = service.createUser(request);
        return ResponseEntity.created(URI.create("/api/users/" + created.username())).body(created);
    }

    @DeleteMapping("/{username}")
    ResponseEntity<Void> delete(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("username") String username) {
        service.deleteUser(username, CurrentUser.subject(jwt));
        return ResponseEntity.noContent().build();
    }
}
