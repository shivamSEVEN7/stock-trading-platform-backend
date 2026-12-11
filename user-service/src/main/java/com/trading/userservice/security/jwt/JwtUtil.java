package com.trading.userservice.security.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Date;

@Component
public class JwtUtil {

    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final long expirationSeconds;

    public JwtUtil(
            @Value("${jwt.private-key-path}") String privateKeyPath,
            @Value("${jwt.public-key-path}") String publicKeyPath,
            @Value("${jwt.access-expiry}") long expirationSeconds,
            ResourceLoader resourceLoader) throws Exception {
        this.privateKey = loadPrivateKey(privateKeyPath, resourceLoader);
        this.publicKey = loadPublicKey(publicKeyPath, resourceLoader);
        this.expirationSeconds = expirationSeconds;
    }

    private PrivateKey loadPrivateKey(String path, ResourceLoader resourceLoader) throws Exception {
        String pem = resourceLoader.getResource(path).getContentAsString(StandardCharsets.UTF_8);
        String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] keyBytes = Base64.getDecoder().decode(base64);
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance("RSA").generatePrivate(spec);
    }

    private PublicKey loadPublicKey(String path, ResourceLoader resourceLoader) throws Exception {
        String pem = resourceLoader.getResource(path).getContentAsString(StandardCharsets.UTF_8);
        String base64 = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] keyBytes = Base64.getDecoder().decode(base64);
        X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return kf.generatePublic(spec);
    }

    public String generateToken(String userId, String username, String role) {

        Date issuedAt = new Date();

        Date expiresAt = new Date(
                issuedAt.getTime() + (expirationSeconds * 1000)
        );

        return Jwts.builder()
                .subject(username)
                .claim("userId", userId)
                .claim("role", role)
                .issuer("user-service")
                .issuedAt(issuedAt)
                .expiration(expiresAt)
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
    }

    public String extractTokenFromHeader(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7);
        }
        return null;
    }

    public String extractUsernameFromToken(String token) {
        return extractClaims(token).getSubject();
    }

    private Claims extractClaims(String token) {
        return Jwts.parser()
                .verifyWith(publicKey) // Verifies signature using the Public Key
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean verifyToken(String token, UserDetails userDetails) {
        try {
            String extractedUsername = extractUsernameFromToken(token);
            return (extractedUsername.equals(userDetails.getUsername()) && !isTokenExpired(token));
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private boolean isTokenExpired(String token) {
        return extractClaims(token).getExpiration().before(new Date());
    }

    public String extractTokenFromCookie(HttpServletRequest request) {
        var cookie = WebUtils.getCookie(request, "JWT");
        return cookie != null ? cookie.getValue() : null;
    }
}