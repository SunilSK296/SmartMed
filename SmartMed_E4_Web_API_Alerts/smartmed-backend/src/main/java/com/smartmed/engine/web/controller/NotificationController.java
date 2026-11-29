package com.smartmed.engine.web.controller;

import com.smartmed.engine.web.notification.NotificationDoc;
import com.smartmed.engine.web.notification.NotificationService;
import com.smartmed.security.AuthUser;
import com.smartmed.security.CurrentUser;
import com.smartmed.security.Roles;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize(Roles.ANY)
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public List<NotificationDoc> list(@RequestParam(defaultValue = "50") int limit) {
        return service.listFor(CurrentUser.require().role(), Math.min(Math.max(limit, 1), 200));
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unread() {
        AuthUser u = CurrentUser.require();
        return Map.of("unread", service.unreadCount(u.role(), u.id()));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<Void> read(@PathVariable String id) {
        service.markRead(id, CurrentUser.require().id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/read-all")
    public ResponseEntity<Void> readAll() {
        AuthUser u = CurrentUser.require();
        service.markAllRead(u.role(), u.id());
        return ResponseEntity.noContent().build();
    }
}
