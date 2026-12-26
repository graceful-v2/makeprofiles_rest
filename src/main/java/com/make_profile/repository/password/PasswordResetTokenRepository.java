package com.make_profile.repository.password;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.make_profile.entity.password.PasswordResetTokenEntity;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, Long> {

    @Query(value = "SELECT * FROM password_reset_tokens WHERE user_id = :userId ORDER BY id DESC LIMIT 1", nativeQuery = true)
    PasswordResetTokenEntity findLastUserId(@Param("userId") Long userId);
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = """
            DELETE FROM password_reset_tokens WHERE user_id = :userId
            AND EXISTS (SELECT 1 FROM (SELECT otp, expiry_date FROM password_reset_tokens
                WHERE user_id = :userId ORDER BY id DESC LIMIT 1) latest
                WHERE latest.otp = :otp AND latest.expiry_date > :now)
            """, nativeQuery = true)
    int deleteVerified(@Param("userId") Long userId, @Param("otp") String otp,
            @Param("now") java.time.LocalDateTime now);

    default int consumeLatest(Long userId, String otp, java.time.LocalDateTime now) {
        return deleteVerified(userId, otp, now) > 0 ? 1 : 0;
    }
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = """
            UPDATE password_reset_tokens SET attempts=attempts+1
            WHERE id=:id AND attempts<5 AND expiry_date>CURRENT_TIMESTAMP
            """, nativeQuery=true)
    int claimAttempt(@Param("id") Long id);
}