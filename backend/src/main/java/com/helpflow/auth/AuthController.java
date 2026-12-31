package com.helpflow.auth;

import com.helpflow.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final Sessions sessions;

    AuthController(Sessions sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/login")
    ApiResponse<Sessions.LoginResult> login(@Valid @RequestBody Login request) {
        return new ApiResponse<>(sessions.login(request.tenantCode(), request.username(), request.password()));
    }

    @GetMapping("/me")
    ApiResponse<Sessions.SessionUser> me(@AuthenticationPrincipal Actor actor) {
        return new ApiResponse<>(Sessions.SessionUser.from(actor));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@AuthenticationPrincipal Actor actor) {
        sessions.logout(actor);
    }

    record Login(@NotBlank @Pattern(regexp = "[a-z0-9-]{1,40}") String tenantCode,
                 @NotBlank @Pattern(regexp = "[a-zA-Z0-9_.-]{1,40}") String username,
                 @NotBlank @Size(max = 72) String password) {}
}
