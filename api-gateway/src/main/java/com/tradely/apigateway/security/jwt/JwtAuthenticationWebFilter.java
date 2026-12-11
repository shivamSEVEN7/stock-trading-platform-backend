package com.tradely.apigateway.security.jwt;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class JwtAuthenticationWebFilter implements WebFilter {

    private final JwtUtil jwtUtil;

    public JwtAuthenticationWebFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return chain.filter(exchange);
        }

        String token = jwtUtil.extractTokenFromHeader(authHeader);

        if (token == null) {
            return chain.filter(exchange);
        }

        try {
            // Validate token and extract claims
            var claims = jwtUtil.extractClaims(token);
            String username = claims.getSubject();
            String userId = claims.get("userId", String.class);
            String role = claims.get("role", String.class);

            // Build UserDetails from token claims (no DB lookup for gateway)
            List<SimpleGrantedAuthority> authorities = Collections.emptyList();
            if (role != null) {
                authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
            }

            UserDetails userDetails = User.withUsername(username)
                    .password("") // Not needed for validation
                    .authorities(authorities)
                    .build();

            // Verify token
            if (!jwtUtil.verifyToken(token, userDetails)) {
                return chain.filter(exchange);
            }

            // Create authentication token
            UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                    userDetails, null, userDetails.getAuthorities()
            );

            // Set authentication in reactive context
            return chain.filter(exchange)
                    .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authToken));

        } catch (Exception e) {
            // Token invalid - continue without authentication (let downstream handle 401)
            return chain.filter(exchange);
        }
    }
}