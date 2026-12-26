package com.make_profile.configuration;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import com.make_profile.security.JwtUtil;
import com.make_profile.service.user.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class CustomOAuth2AuthenticationSuccessHandler implements AuthenticationSuccessHandler {
    private final JwtUtil tokens;
    private final UserService users;
    private final URI origin;

    public CustomOAuth2AuthenticationSuccessHandler(JwtUtil tokens, @org.springframework.context.annotation.Lazy UserService users,
            @Value("${MAKEPROFILES_UI_ORIGIN:http://localhost:4200}") URI origin) {
        this.tokens = tokens;
        this.users = users;
        this.origin = origin;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException {
        if (!(authentication.getPrincipal() instanceof OidcUser google)
                || !Boolean.TRUE.equals(google.getEmailVerified()) || google.getEmail() == null) {
            response.sendError(401);
            return;
        }
        String path = "/candidate";
        String reference = null;
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                try {
                    String value = java.net.URLDecoder.decode(cookie.getValue(), StandardCharsets.UTF_8);
                    if ("reference".equals(cookie.getName()) && value.length() <= 100) reference = value;
                    if ("redirect_uri".equals(cookie.getName())) {
                        URI requested = URI.create(value);
                        String target = requested.getFragment() == null ? requested.getPath()
                                : requested.getFragment().split("[?]", 2)[0];
                        if (target != null && Set.of("/candidate", "/mob-candidate").contains(target)) path = target;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Ignore invalid optional preferences.
                }
            }
        }
        var user = users.createGoogleUser(google.getFullName(), google.getEmail(), reference);
        if (user == null) { response.sendError(401); return; }
        String fragment = path + "?token=" + tokens.generateTokenGoogle(user.getUserName())
                + "&userName=" + java.net.URLEncoder.encode(user.getUserName(), StandardCharsets.UTF_8)
                + "&email=" + java.net.URLEncoder.encode(user.getEmail(), StandardCharsets.UTF_8)
                + "&userId=" + user.getId();
        response.setHeader("Referrer-Policy", "no-referrer");
        response.sendRedirect(UriComponentsBuilder.fromUri(origin).replacePath("/").replaceQuery(null)
                .fragment(fragment).build(true).toUriString());
    }
}
