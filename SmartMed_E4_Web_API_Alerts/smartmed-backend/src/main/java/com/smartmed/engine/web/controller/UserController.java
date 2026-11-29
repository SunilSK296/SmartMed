package com.smartmed.engine.web.controller;

import com.smartmed.engine.web.dto.Dtos;
import com.smartmed.users.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Profile / settings of the signed-in user. */
@RestController
@RequestMapping("/api/v1/users/me")
@PreAuthorize("isAuthenticated()")
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping
    public Dtos.UserDto get() {
        return Dtos.UserDto.from(users.me());
    }

    @PutMapping
    public Dtos.UserDto update(@Valid @RequestBody UserService.ProfileRequest r) {
        return Dtos.UserDto.from(users.updateProfile(r));
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody UserService.PasswordRequest r) {
        users.changePassword(r);
        return ResponseEntity.noContent().build();
    }
}
