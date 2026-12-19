package com.smartmed.engine.web.controller;

import com.smartmed.auth.AuthService;
import com.smartmed.auth.LoginRequest;
import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.users.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService auth;
    private final UserService users;

    public AuthController(AuthService auth, UserService users) {
        this.auth = auth;
        this.users = users;
    }

    @PostMapping("/login")
    public Dtos.LoginResponse login(@Valid @RequestBody LoginRequest r) {
        AuthService.LoginResult res = auth.login(r.username().trim(), r.password());
        return new Dtos.LoginResponse(res.token(), "Bearer", res.expiresAt(), Dtos.UserDto.from(res.user()));
    }

    @PostMapping("/logout")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String header) {
        auth.logout(header != null && header.startsWith("Bearer ") ? header.substring(7) : null);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public Dtos.UserDto me() {
        return Dtos.UserDto.from(users.me());
    }
}
