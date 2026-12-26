package com.make_profile.security;

import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
public class SessionController {
    private final JwtUtil tokens;
    private final JdbcTemplate db;

    public SessionController(JwtUtil tokens, JdbcTemplate db) {
        this.tokens = tokens;
        this.db = db;
    }

    @PostMapping("/logout")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader("Authorization") String authorization) {
        var token = tokens.claims(authorization.substring(7));
        db.update("DELETE FROM mp_revoked_session WHERE expires_at < CURRENT_TIMESTAMP");
        db.update("INSERT IGNORE INTO mp_revoked_session(id,expires_at) VALUES(?,?)",
                token.getId(), new Timestamp(token.getExpiration().getTime()));
    }
}
