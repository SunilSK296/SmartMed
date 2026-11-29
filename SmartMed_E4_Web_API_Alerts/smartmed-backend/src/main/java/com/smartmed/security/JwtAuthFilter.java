package com.smartmed.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Reads {@code Authorization: Bearer <jwt>}, rejects revoked tokens and populates the security context. */
/**
 * NOT a Spring bean on purpose: a Filter bean would also be registered as a global servlet filter, run before the
 * security chain and have its authentication wiped by SecurityContextHolderFilter. It is created in SecurityConfig.
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwt;
    private final MongoTemplate mongo;

    public JwtAuthFilter(JwtService jwt, MongoTemplate mongo) {
        this.jwt = jwt;
        this.mongo = mongo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            jwt.parse(header.substring(7)).ifPresent(p -> {
                if (mongo.findById(p.jti(), RevokedToken.class) == null) {
                    var auth = new UsernamePasswordAuthenticationToken(p.user(), p.jti(),
                            List.of(new SimpleGrantedAuthority(p.user().role().authority())));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            });
        }
        chain.doFilter(req, res);
    }
}
