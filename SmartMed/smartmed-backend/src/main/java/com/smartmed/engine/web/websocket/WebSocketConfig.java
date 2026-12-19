package com.smartmed.engine.web.websocket;

import com.smartmed.config.AppProperties;
import java.util.Arrays;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final WebSocketHub hub;
    private final JwtHandshakeInterceptor interceptor;
    private final AppProperties props;

    public WebSocketConfig(WebSocketHub hub, JwtHandshakeInterceptor interceptor, AppProperties props) {
        this.hub = hub;
        this.interceptor = interceptor;
        this.props = props;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        String[] origins = Arrays.stream(props.cors().allowedOrigins().split(",")).map(String::trim)
                .toArray(String[]::new);
        registry.addHandler(hub, "/ws").addInterceptors(interceptor).setAllowedOrigins(origins);
    }
}
