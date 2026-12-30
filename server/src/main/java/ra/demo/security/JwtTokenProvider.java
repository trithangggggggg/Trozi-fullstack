package ra.demo.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import ra.demo.model.entity.User;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.security.Key;
import java.time.Instant;
import java.util.Date;

@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.expiration:3600000}")
    private long jwtExpiration; // Default 1 Hour in ms

    private Key key;

    private final UserRepository users;
    private final AccountMac accountMac;

    public record Session(User account, Instant expiresAt) {}

    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(jwtSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public String generateToken(String email) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtExpiration);

        User account = users.findByEmail(email).orElseThrow(() -> new JwtException("Account unavailable"));
        return Jwts.builder()
                .claim("account", accountMac.stamp(account))
                .claim("session", account.getSessionVersion())
                .setSubject(email)
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    public String generateToken(Authentication authentication) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        return generateToken(userDetails.getUsername());
    }

    public Session verifySession(String token) {
        Claims claims = Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token).getBody();
        if (claims.getSubject() == null || claims.getExpiration() == null) {
            throw new JwtException("Invalid session");
        }
        User account = users.findByEmail(claims.getSubject())
                .orElseThrow(() -> new JwtException("Account unavailable"));
        // Tokens issued before session versioning belong to the initial version only.
        Long version = claims.get("session", Long.class);
        if (account.getStatus() != UserStatus.ACTIVE || account.getSessionVersion() != (version == null ? 0L : version)
                || !accountMac.matches(accountMac.stamp(account), claims.get("account", String.class))) {
            throw new JwtException("Session revoked");
        }
        return new Session(account, claims.getExpiration().toInstant());
    }

    public String getEmailFromJWT(String token) {
        return verifySession(token).account().getEmail();
    }

    public boolean validateToken(String token) {
        try {
            verifySession(token);
            return true;
        } catch (JwtException | IllegalArgumentException invalid) {
            return false;
        }
    }
}
