package com.make_profile.service.impl.resume;

import com.make_profile.dto.master.ResumeTemplateDto;
import com.make_profile.repository.user.UserRepository;
import com.make_profile.service.master.CreditsService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class LegacyPdfAccess {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final UserRepository users;
    private final CreditsService credits;
    private final Path store;

    LegacyPdfAccess(JdbcTemplate db, TransactionTemplate tx, UserRepository users, CreditsService credits,
            @Value("${MAKEPROFILES_LEGACY_PDF_STORE:C:/pdf-store}") String store) {
        this.db = db;
        this.tx = tx;
        this.users = users;
        this.credits = credits;
        this.store = Path.of(store);
    }

    private long owner() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Long user = auth == null ? null : users.getUserId(auth.getName());
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return user;
    }

    void register(String job, Long user, String template) {
        if (!Objects.equals(owner(), user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        db.update("INSERT INTO mp_legacy_pdf_job(id,user_id,template_name) VALUES(?,?,?)", job, user, template);
    }

    Path preview(String job) {
        var rows = db.queryForList("SELECT id FROM mp_legacy_pdf_job WHERE id=? AND user_id=?", job, owner());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return store.resolve(UUID.fromString(job) + ".pdf");
    }

    byte[] previewBytes(String job) {
        Path file = preview(job);
        try {
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : new byte[0];
        } catch (IOException unavailable) {
            return new byte[0];
        }
    }

    byte[] purchase(String job) {
        byte[] pdf = previewBytes(job);
        if (pdf.length == 0) return pdf;
        long user = owner();
        tx.executeWithoutResult(status -> {
            db.queryForObject("SELECT id FROM user WHERE id=? FOR UPDATE", Long.class, user);
            var rows = db.queryForList("""
                    SELECT purchased_at,template_name FROM mp_legacy_pdf_job WHERE id=? AND user_id=? FOR UPDATE
                    """, job, user);
            if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            var row = rows.get(0);
            if (row.get("purchased_at") != null) return;
            var template = new ResumeTemplateDto();
            template.setTemplateName(row.get("template_name").toString());
            if (!credits.useCredit(template, user)) throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "One credit is required.");
            db.update("UPDATE mp_legacy_pdf_job SET purchased_at=CURRENT_TIMESTAMP WHERE id=?", job);
        });
        return pdf;
    }
}
