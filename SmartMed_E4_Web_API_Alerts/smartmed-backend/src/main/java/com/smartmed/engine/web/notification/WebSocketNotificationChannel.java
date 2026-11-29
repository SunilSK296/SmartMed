package com.smartmed.engine.web.notification;

import com.smartmed.engine.web.websocket.WebSocketHub;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Pushes notifications to connected browsers of the audience roles. */
@Component
public class WebSocketNotificationChannel implements NotificationChannel {

    private final WebSocketHub hub;
    private final NotificationFailureSimulator simulator;

    public WebSocketNotificationChannel(WebSocketHub hub, NotificationFailureSimulator simulator) {
        this.hub = hub;
        this.simulator = simulator;
    }

    @Override
    public String name() {
        return "websocket";
    }

    @Override
    public void deliver(NotificationDoc n) {
        if (simulator.shouldFail()) {
            throw new IllegalStateException("Simulated channel failure");
        }
        hub.broadcast("notification", Map.of("id", n.id, "type", n.type, "severity", n.severity, "title", n.title,
                "message", n.message, "createdAt", n.createdAt.toString()), n.audience);
    }
}
