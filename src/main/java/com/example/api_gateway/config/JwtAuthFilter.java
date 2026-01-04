package com.example.api_gateway.config;

import com.example.api_gateway.exception.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.security.Key;

@Component
public class JwtAuthFilter extends AbstractGatewayFilterFactory<JwtAuthFilter.Config> {

    @Value("${jwt.secret}")
    private String secretKey;


    public JwtAuthFilter() {
        super(Config.class);
    }

    public static class Config { }
    private static final Logger logger = LoggerFactory.getLogger(JwtAuthFilter.class);

    private Key getSigningKey() {
        byte[] keyBytes = Decoders.BASE64.decode(secretKey);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            System.out.println(">>> JwtAuthFilter is EXECUTING for request: " + exchange.getRequest().getPath());
            try {
                ServerHttpRequest request = exchange.getRequest();
                String path = request.getPath().toString();
                logger.info(">>> JwtAuthFilter triggered for path: {}", path);

                if (!request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION)) {
                    logger.warn(">>> AUTH FAIL: No Authorization header");
                    return unauthorized(exchange);
                }

                String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
                if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                    logger.warn(">>> AUTH FAIL: Invalid Bearer format");
                    return unauthorized(exchange);
                }

                String token = authHeader.substring(7);

                Claims claims = Jwts.parser()
                        .verifyWith((SecretKey) getSigningKey())
                        .build()
                        .parseSignedClaims(token)
                        .getPayload();

                logger.info(">>> AUTH SUCCESS: User {}", claims.getSubject());

                // Pass user info to downstream microservices via headers
                ServerWebExchange mutatedExchange = exchange.mutate()
                        .request(request.mutate()
                                .header("X-User-Id", String.valueOf(claims.get("id")))
                                .header("X-User-Email", String.valueOf(claims.get("emailId")))
                                .build())
                        .build();

                return chain.filter(mutatedExchange);

            } catch (JwtException e) {
                logger.error(">>> JWT ERROR: {}", e.getMessage());
                return unauthorized(exchange);
            } catch (Exception e) {
                logger.error(">>> CRITICAL ERROR: {}", e.getMessage(), e);
                return unauthorized(exchange);
            }
        };
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange){
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }
}