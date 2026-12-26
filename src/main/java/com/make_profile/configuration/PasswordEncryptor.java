package com.make_profile.configuration;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class PasswordEncryptor extends BCryptPasswordEncoder {
    public String encryptPassword(String password) {
        return encode(password);
    }

    public boolean isLegacy(String stored) {
        return stored != null && !stored.startsWith("$2");
    }

    public boolean matchesLegacy(String password, String stored) {
        if (!isLegacy(stored)) return false;
        StringBuilder historical = new StringBuilder();
        for (int index = 0; index < password.length(); index++) {
            historical.append(password.charAt(index)).append(index);
        }
        return java.security.MessageDigest.isEqual(
                historical.reverse().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                stored.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
