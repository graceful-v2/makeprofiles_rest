package com.make_profile.security;

import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@Component
public class JwtUtil {

	private final SecretKey SECRET_KEY;

    public JwtUtil(@org.springframework.beans.factory.annotation.Value("${makeprofiles.jwt-key}") String key) {
        this.SECRET_KEY = Keys.hmacShaKeyFor(java.util.Base64.getDecoder().decode(key));
    }

	public String generateToken(String userName) {
		return Jwts.builder().id(java.util.UUID.randomUUID().toString()).subject(userName).issuedAt(new Date())
				.expiration(new Date(System.currentTimeMillis() + 1000 * 60 * 60 * 24))
				.signWith(SECRET_KEY, Jwts.SIG.HS256).compact();
	}

	public String generateTokenGoogle(String userName) {
		return Jwts.builder().id(java.util.UUID.randomUUID().toString()).subject(userName).issuedAt(new Date())
				.expiration(new Date(System.currentTimeMillis() + 1000 * 60 * 60 * 24))
				.signWith(SECRET_KEY, Jwts.SIG.HS256).compact();
	}

	public boolean validateToken(String token, UserDetails userDetails) {
		return extractUsername(token).equals(userDetails.getUsername());
	}

	public String extractUsername(String token) {
		return claims(token).getSubject();
	}
    public io.jsonwebtoken.Claims claims(String token) {
        var claims = Jwts.parser().verifyWith(SECRET_KEY).build().parseSignedClaims(token).getPayload();
        if (claims.getId() == null || claims.getExpiration() == null)
            throw new io.jsonwebtoken.JwtException("Invalid session");
        return claims;
    }
}