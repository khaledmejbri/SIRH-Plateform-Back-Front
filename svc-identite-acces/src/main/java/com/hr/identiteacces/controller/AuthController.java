package com.hr.identiteacces.controller;

import com.hr.identiteacces.dto.ActiverCompteRequest;
import com.hr.identiteacces.dto.AuthResponse;
import com.hr.identiteacces.dto.RefreshTokenRequest;
import com.hr.identiteacces.dto.SigninRequest;
import com.hr.identiteacces.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@PreAuthorize("permitAll()")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/signin")
    public ResponseEntity<AuthResponse> signin(@Valid @RequestBody SigninRequest request) {
        AuthResponse response = authService.signin(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@RequestBody(required = false) RefreshTokenRequest request) {
        AuthResponse response = authService.refresh(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(@RequestBody(required = false) RefreshTokenRequest request) {
        authService.logout(request);
        return ResponseEntity.ok(Map.of("message", "Déconnexion réussie"));
    }

    @PostMapping("/activer-compte")
    public ResponseEntity<Map<String, String>> activerCompte(@Valid @RequestBody ActiverCompteRequest request) {
        authService.activerCompte(request);
        return ResponseEntity.ok(Map.of("message", "Compte activé avec succès"));
    }
}
