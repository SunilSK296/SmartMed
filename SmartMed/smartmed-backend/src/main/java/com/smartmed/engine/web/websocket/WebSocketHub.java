package com.smartmed.engine.web.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class WebSocketHub extends TextWebSocketHandler {
    private static final Logger LOG = LoggerFactory.getLogger(WebSocketHub.class);

    private final ObjectMapper mapper;
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public WebSocketHub(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5000, 256 * 1024));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session.getId());
    }

    public int connectedCount() {
        return sessions.size();
    }

    public void broadcast(String type, Object payload, Collection<String> roles) {
        if (sessions.isEmpty()) {
            return;
        }
        String json;
        try {
            json = mapper.writeValueAsString(Map.of("type", type, "payload", payload));
        } catch (IOException e) {
            LOG.warn("Cannot serialise websocket message {}: {}", type, e.getMessage());
            return;
        }
        TextMessage msg = new TextMessage(json);
        for (WebSocketSession s : sessions.values()) {
            Object role = s.getAttributes().get("role");
            if (roles != null && !roles.isEmpty() && (role == null || !roles.contains(role.toString()))) {
                continue;
            }
            try {
                if (s.isOpen()) {
                    s.sendMessage(msg);
                }
            } catch (IOException | RuntimeException e) {
                sessions.remove(s.getId());
            }
        }
    }
}
