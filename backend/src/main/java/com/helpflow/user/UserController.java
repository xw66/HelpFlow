package com.helpflow.user;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import com.helpflow.user.AccountMapper.UserView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/admin")
class UserController {
    private final UserService users;

    UserController(UserService users) {
        this.users = users;
    }

    @GetMapping("/users")
    ApiResponse<UserService.UserPage> users(@AuthenticationPrincipal Actor actor,
                                            @RequestParam(defaultValue = "1") @Min(1) int page,
                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new ApiResponse<>(users.list(actor, page, size));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<UserView> create(@AuthenticationPrincipal Actor actor, @Valid @RequestBody CreateUser request) {
        return new ApiResponse<>(users.create(actor, request));
    }

    @PutMapping("/users/{userId}")
    ApiResponse<UserView> update(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long userId,
                                 @Valid @RequestBody UpdateUser request) {
        return new ApiResponse<>(users.update(actor, userId, request));
    }

    @GetMapping("/roles")
    ApiResponse<List<UserService.RoleView>> roles(@AuthenticationPrincipal Actor actor) {
        return new ApiResponse<>(users.roles(actor));
    }

    @PutMapping("/roles/{role}")
    ApiResponse<UserService.RoleView> role(@AuthenticationPrincipal Actor actor, @PathVariable Role role,
                                           @Valid @RequestBody UpdateRole request) {
        return new ApiResponse<>(users.updateRole(actor, role, request.permissions()));
    }

    record CreateUser(@NotBlank @Pattern(regexp = "[a-zA-Z0-9_.-]{1,40}") String username,
                      @NotBlank @Size(max = 80) String displayName, @NotNull Role role,
                      @NotBlank @Size(min = 12, max = 72) String password) {}

    record UpdateUser(@NotBlank @Size(max = 80) String displayName, @NotNull Role role, @NotNull Boolean active,
                      @Size(min = 12, max = 72) String password) {}

    record UpdateRole(@NotNull Set<@NotNull Permission> permissions) {}
}
