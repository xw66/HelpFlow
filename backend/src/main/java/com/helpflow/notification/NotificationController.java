package com.helpflow.notification;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.helpflow.user.Permission.TICKET_USE;

@RestController
@RequestMapping("/api/notifications")
class NotificationController {
    private final Notifications notifications;

    NotificationController(Notifications notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    ApiResponse<List<Notifications.Notice>> inbox(@AuthenticationPrincipal Actor actor) {
        actor.require(TICKET_USE);
        return new ApiResponse<>(notifications.inbox(actor.tenantId(), actor.userId()));
    }

    @GetMapping("/unread-count")
    ApiResponse<Long> unreadCount(@AuthenticationPrincipal Actor actor) {
        actor.require(TICKET_USE);
        return new ApiResponse<>(notifications.unreadCount(actor.tenantId(), actor.userId()));
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        actor.require(TICKET_USE);
        notifications.read(actor.tenantId(), actor.userId(), id);
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAll(@AuthenticationPrincipal Actor actor) {
        actor.require(TICKET_USE);
        notifications.readAll(actor.tenantId(), actor.userId());
    }
}
