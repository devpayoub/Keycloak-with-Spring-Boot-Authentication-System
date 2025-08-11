package com.oauth.keycloak.springbootauth.controller;

import com.oauth.keycloak.springbootauth.config.KeycloakProvider;
import com.oauth.keycloak.springbootauth.http.requests.CreateUserRequest;
import com.oauth.keycloak.springbootauth.http.requests.LoginRequest;
import com.oauth.keycloak.springbootauth.service.KeycloakAdminClientService;
import com.oauth.keycloak.springbootauth.service.TokenService;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.AccessTokenResponse;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.bind.annotation.*;

import javax.validation.constraints.NotNull;
import javax.ws.rs.BadRequestException;
import javax.ws.rs.core.Response;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/user")
public class UserController {

    @Value("${keycloak.auth-server-url}")
    public String serverURL;

    @Value("${keycloak.realm}")
    public String realm;

    @Value("${keycloak.resource}")
    public String clientID;

    private final KeycloakAdminClientService kcAdminClient;
    private final KeycloakProvider kcProvider;
    private final TokenService tokenService;
    private final JavaMailSender javaMailSender;

    private static final Logger LOG = LoggerFactory.getLogger(UserController.class);

    @Autowired
    public UserController(KeycloakAdminClientService kcAdminClient, KeycloakProvider kcProvider,
                          TokenService tokenService, JavaMailSender javaMailSender) {
        this.kcAdminClient = kcAdminClient;
        this.kcProvider = kcProvider;
        this.tokenService = tokenService;
        this.javaMailSender = javaMailSender;
    }

    @PostMapping(value = "/create")
    public ResponseEntity<?> createUser(@RequestBody CreateUserRequest user) {
        Response createdResponse = kcAdminClient.createKeycloakUser(user);

        if (createdResponse.getStatus() != 201) {
            LOG.error("Failed to create user: " + createdResponse.readEntity(String.class));
        }

        return ResponseEntity.status(createdResponse.getStatus()).build();
    }

    @PostMapping("/login")
    public ResponseEntity<AccessTokenResponse> login(@NotNull @RequestBody LoginRequest loginRequest) {
        Keycloak keycloak = kcProvider.newKeycloakBuilderWithPasswordCredentials(loginRequest.getUsername(), loginRequest.getPassword()).build();

        AccessTokenResponse accessTokenResponse = null;
        try {
            accessTokenResponse = keycloak.tokenManager().getAccessToken();
            return ResponseEntity.status(HttpStatus.OK).body(accessTokenResponse);
        } catch (BadRequestException ex) {
            LOG.warn("Invalid account. User probably hasn't verified email.", ex);
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(accessTokenResponse);
        }
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<String> forgotPassword(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        if (email == null) {
            return ResponseEntity.badRequest().body("Email is required");
        }

        // Generate a token
        String token = tokenService.generateToken(email);

        // Send the token in an email
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom("test@libinjames.com");
        message.setTo(email);
        message.setSubject("Password Reset Request");
        message.setText("To reset your password, click the link below:\n"
                + "http://localhost:8081/reset-password?token=" + token); // Redirect to your Angular app
        javaMailSender.send(message);

        return ResponseEntity.ok("Password reset email sent");
    }

    @PostMapping("/reset-password")
    public ResponseEntity<String> resetPassword(@RequestBody Map<String, String> request) {
        String token = request.get("token");
        String newPassword = request.get("newPassword");
        if (token == null || newPassword == null) {
            return ResponseEntity.badRequest().body("Token and newPassword are required");
        }

        // Validate the token
        if (!tokenService.validateToken(token)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid or expired token");
        }

        // Extract the email from the token
        String email = tokenService.getEmailFromToken(token);

        // Reset the password in Keycloak
        Keycloak keycloak = kcProvider.getInstance();
        UsersResource usersResource = keycloak.realm(realm).users();

        // Find the user by email
        List<UserRepresentation> users = usersResource.search(email);
        if (users.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("User not found");
        }

        // Update the password
        UserResource userResource = usersResource.get(users.get(0).getId());
        CredentialRepresentation credential = new CredentialRepresentation();
        credential.setType(CredentialRepresentation.PASSWORD);
        credential.setValue(newPassword);
        credential.setTemporary(false);

        userResource.resetPassword(credential);

        return ResponseEntity.ok("Password reset successfully");
    }
}