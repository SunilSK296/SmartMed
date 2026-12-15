package com.smartmed.engine.web.websocket;

import com.smartmed.security.JwtService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/** Authenticates the WebSocket handshake with the JWT passed as {@code ?token=}; the role is kept on the session. */
@Component
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtService jwt;

    public JwtHandshakeInterceptor(JwtService jwt) {
        this.jwt = jwt;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        if (request instanceof ServletServerHttpRequest r) {
            String token = r.getServletRequest().getParameter("token");
            if (token != null) {
                var parsed = jwt.parse(token);
                if (parsed.isPresent()) {
                    attributes.put("role", parsed.get().user().role().name());
                    attributes.put("userId", parsed.get().user().id());
                    return true;
                }
            }
        }
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                               Exception exception) {
    }
}
