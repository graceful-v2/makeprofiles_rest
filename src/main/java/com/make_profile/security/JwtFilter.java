package com.make_profile.security;

import java.io.IOException;
import java.util.List;

import com.make_profile.repository.user.UserRepository;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtFilter extends OncePerRequestFilter {
    private final JwtUtil jwt;
    private final UserRepository users;

    private final org.springframework.jdbc.core.JdbcTemplate db;

    public JwtFilter(JwtUtil jwt, UserRepository users, org.springframework.jdbc.core.JdbcTemplate db) {
        this.db = db;
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            try {
                var session = jwt.claims(authorization.substring(7));
                if (db.queryForObject("SELECT COUNT(*) FROM mp_revoked_session WHERE id=?",
                        Integer.class, session.getId()) > 0) {
                    response.sendError(401);
                    return;
                }
                var user = users.findByUserName(session.getSubject());
                if (user == null) {
                    response.sendError(401);
                    return;
                }
                String username = request.getHeader("username");
                String userId = request.getHeader("userId");
                if ((username != null && !user.getUserName().equalsIgnoreCase(username))
                        || (userId != null && !user.getId().toString().equals(userId))) {
                    response.sendError(403);
                    return;
                }
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(user.getUserName(), null,
                                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
            } catch (JwtException | IllegalArgumentException e) {
                response.sendError(401);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
