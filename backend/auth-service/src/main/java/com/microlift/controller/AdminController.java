package com.microlift.controller;

import com.microlift.dto.UserResponse;
import com.microlift.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Administration", description = "User management for administrators")
public class AdminController {

    private final AuthService authService;

    public AdminController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/beneficiaries")
    @Operation(summary = "List beneficiaries")
    public List<UserResponse> getBeneficiaries() {
        return authService.getAllBeneficiaries();
    }

    @DeleteMapping("/users/{userId}")
    @Operation(summary = "Delete a user")
    public void deleteUser(@PathVariable Long userId) {
        authService.deleteUser(userId);
    }
}
