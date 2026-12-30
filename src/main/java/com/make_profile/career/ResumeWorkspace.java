package com.make_profile.career;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.make_profile.dto.candidates.CandidateDto;
import com.make_profile.exception.MakeProfileException;
import com.make_profile.repository.user.UserRepository;
import com.make_profile.service.resume.CreateResumeTemplateService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ResumeWorkspace {
    static final String REQUEST_QUEUE = "mp.career.pdf.request";
    static final String RESPONSE_QUEUE = "mp.career.pdf.response";
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final UserRepository users;
    private final ObjectMapper json;
    private final CreateResumeTemplateService renderer;
    private final RabbitTemplate rabbit;
    private final Path store;
    private final boolean workerEnabled;

    public ResumeWorkspace(JdbcTemplate db, TransactionTemplate transactions, UserRepository users,
            ObjectMapper json, CreateResumeTemplateService renderer, RabbitTemplate rabbit,
            @Value("${makeprofiles.pdf-store:./career-pdf-store}") String store,
            @Value("${makeprofiles.pdf-worker-enabled:false}") boolean workerEnabled) {
        this.db = db;
        this.transactions = transactions;
        this.users = users;
        this.json = json;
        this.renderer = renderer;
        this.rabbit = rabbit;
        this.store = Path.of(store).toAbsolutePath().normalize();
        this.workerEnabled = workerEnabled;
    }

    long owner(String principal) {
        Long id = users.getUserId(principal);
        if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return id;
    }

    List<Map<String, Object>> list(long user) {
        return db.queryForList("""
                SELECT r.id, r.title, r.revision, r.updated_at,
                       IF(JSON_TYPE(r.draft) = 'NULL', 1, 0) AS archived
                FROM mp_resume r
                WHERE r.user_id = ? AND (JSON_TYPE(r.draft) <> 'NULL' OR EXISTS (
                    SELECT 1 FROM mp_resume_version v
                    JOIN mp_resume_purchase p ON p.version_id=v.id WHERE v.resume_id=r.id
                ))
                ORDER BY archived, r.updated_at DESC LIMIT 100
                """, user);
    }

    Map<String, Object> load(long user, String id) {
        var rows = db.queryForList("SELECT id, title, draft, revision FROM mp_resume WHERE id = ? AND user_id = ? AND JSON_TYPE(draft) <> 'NULL'", id, user);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }

    Map<String, Object> create(long user, Draft draft) {
        validate(draft);
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO mp_resume(id,user_id,title,draft) VALUES(?,?,?,?)",
                id, user, draft.title().strip(), draft.profile().toString());
        return load(user, id);
    }

    Map<String, Object> save(long user, String id, Draft draft) {
        validate(draft);
        load(user, id);
        int changed = db.update("""
                UPDATE mp_resume SET draft=?, title=?, revision=revision+1
                WHERE id=? AND user_id=? AND revision=? AND JSON_TYPE(draft) <> 'NULL'
                """, draft.profile().toString(), draft.title().strip(), id, user, draft.revision());
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "This resume changed in another tab.");
        return load(user, id);
    }

    void delete(long user, String id, long revision) {
        load(user, id);
        // Clear the editable draft while retaining version ownership and purchase history.
        if (db.update("""
                UPDATE mp_resume SET draft=CAST('null' AS JSON), revision=revision+1
                WHERE id=? AND user_id=? AND revision=? AND JSON_TYPE(draft) <> 'NULL'
                """, id, user, revision) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This resume changed. Refresh before deleting.");
        }
    }

    long availableCredits(long user) {
        return db.queryForObject("SELECT COALESCE(SUM(FLOOR(credit_available)),0) FROM credits WHERE user_id=? AND credit_available>=1",
                Long.class, user);
    }

    private void validate(Draft draft) {
        if (draft == null || draft.title() == null || draft.title().isBlank() || draft.title().length() > 120
                || draft.profile() == null || !draft.profile().isObject() || draft.profile().toString().length() > 120_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the resume name and details.");
        }
        template(draft.profile());
    }

    private int pageLimit(JsonNode profile) {
        int pages = profile.path("maxPages").asInt(20);
        return pages == 1 || pages == 2 ? pages : 20;
    }

    private String template(JsonNode profile) {
        String name = profile.path("templateName").asText("Basic");
        if (AccessibleResume.NAME.equals(name)) return name;
        if (!name.matches("[a-zA-Z][a-zA-Z0-9]{0,49}") ||
                !new org.springframework.core.io.ClassPathResource("resume-templates/" + name + ".ftl").exists() ||
                List.of("Fonts", "Additoinal_Details").contains(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a resume template.");
        }
        return name;
    }

    String preview(long user, String principal, JsonNode profile) throws IOException, MakeProfileException {
        if (profile == null || !profile.isObject() || profile.toString().length() > 120_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String selected = template(profile);
        if (AccessibleResume.NAME.equals(selected)) return AccessibleResume.render(profile);
        CandidateDto candidate = json.readerFor(CandidateDto.class).without(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(profile);
        candidate.setId(null); // Drafts cannot select arbitrary profile photos.
        candidate.setTemplateName(selected);
        String html = renderer.generateResumeHtmlContent(candidate, principal, user,
                profile.path("includePersonalDetails").asBoolean(false)).getResumeContent();
        if (html == null || html.isBlank()) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Unable to render this resume.");
        return html;
    }

    Map<String, Object> enqueue(long user, String principal, String id) throws IOException, MakeProfileException {
        return enqueue(user, principal, id, null);
    }

    Map<String, Object> enqueue(long user, String principal, String id, Long expectedRevision) throws IOException, MakeProfileException {
        var draft = load(user, id);
        if (expectedRevision != null && ((Number) draft.get("revision")).longValue() != expectedRevision) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This resume changed. Open it and try again.");
        }
        if (!workerEnabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "PDF generation is unavailable.");
        JsonNode snapshot = json.readTree(draft.get("draft").toString());
        if (snapshot.path("name").asText().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter your name first.");
        String version = UUID.randomUUID().toString();
        String job = UUID.randomUUID().toString();
        String selectedTemplate = template(snapshot);
        transactions.executeWithoutResult(tx -> {
            db.update("""
                    INSERT INTO mp_resume_version(id,resume_id,revision,snapshot,template_name) VALUES(?,?,?,?,?)
                    ON DUPLICATE KEY UPDATE id=id
                    """, version, id, draft.get("revision"), snapshot.toString(), selectedTemplate);
            db.update("""
                    INSERT INTO mp_pdf_job(id,version_id,state)
                    SELECT ?,id,'PENDING' FROM mp_resume_version WHERE resume_id=? AND revision=?
                    ON DUPLICATE KEY UPDATE id=mp_pdf_job.id
                    """, job, id, draft.get("revision"));
        });
        String storedJob = db.queryForObject("""
                SELECT j.id FROM mp_pdf_job j JOIN mp_resume_version v ON v.id=j.version_id
                WHERE v.resume_id=? AND v.revision=?
                """, String.class, id, draft.get("revision"));
        return publish(user, principal, storedJob, snapshot);
    }

    Map<String, Object> restorePurchasedPdf(long user, String principal, String job) throws IOException, MakeProfileException {
        if (status(user, job).get("purchased_at") == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!workerEnabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "PDF generation is unavailable.");
        String snapshot = db.queryForObject("""
                SELECT v.snapshot FROM mp_resume_version v JOIN mp_pdf_job j ON j.version_id=v.id WHERE j.id=?
                """, String.class, job);
        return publish(user, principal, job, json.readTree(snapshot));
    }

    private Map<String, Object> publish(long user, String principal, String storedJob, JsonNode snapshot) throws IOException, MakeProfileException {
        if (!Files.isRegularFile(file(storedJob))) {
            db.update("UPDATE mp_pdf_job SET state='EXPIRED' WHERE id=? AND state='COMPLETED'", storedJob);
        }
        int claimed = db.update("""
                UPDATE mp_pdf_job SET state='QUEUED', failure_reason=NULL WHERE id=? AND
                (state IN ('PENDING','FAILED','EXPIRED') OR
                (state IN ('QUEUED','PROCESSING') AND updated_at < CURRENT_TIMESTAMP - INTERVAL 5 MINUTE))
                """, storedJob);
        if (claimed == 1) {
            var correlation = new org.springframework.amqp.rabbit.connection.CorrelationData(storedJob);
            try {
                String html = preview(user, principal, snapshot);
                String payload = json.writeValueAsString(Map.of("jobId", storedJob, "htmlContent", html,
                        "maxPages", pageLimit(snapshot)));
                rabbit.convertAndSend("", REQUEST_QUEUE, payload, correlation);
                if (!correlation.getFuture().get(5, java.util.concurrent.TimeUnit.SECONDS).isAck()
                        || correlation.getReturned() != null) {
                    throw new IllegalStateException("PDF publish failed");
                }
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                db.update("UPDATE mp_pdf_job SET state='FAILED' WHERE id=? AND state='QUEUED'", storedJob);
            } catch (Exception failure) {
                org.slf4j.LoggerFactory.getLogger(ResumeWorkspace.class)
                        .warn("Career PDF job {} publish failed ({})", storedJob, failure.getClass().getSimpleName());
                db.update("UPDATE mp_pdf_job SET state='FAILED' WHERE id=? AND state='QUEUED'", storedJob);
            }
        }
        return status(user, storedJob);
    }

    Map<String, Object> status(long user, String job) {
        var rows = db.queryForList("""
                SELECT j.id, j.state, j.pages, j.failure_reason, j.version_id, v.template_name, p.purchased_at
                FROM mp_pdf_job j JOIN mp_resume_version v ON v.id=j.version_id
                JOIN mp_resume r ON r.id=v.resume_id LEFT JOIN mp_resume_purchase p ON p.version_id=v.id
                WHERE j.id=? AND r.user_id=?
                """, job, user);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }

    List<Map<String, Object>> versions(long user, String resume) {
        return db.queryForList("""
                SELECT v.id, v.revision, v.template_name, v.created_at, j.id AS job_id, j.state, j.pages, p.purchased_at
                FROM mp_resume_version v JOIN mp_pdf_job j ON j.version_id=v.id
                LEFT JOIN mp_resume_purchase p ON p.version_id=v.id
                JOIN mp_resume r ON r.id=v.resume_id
                WHERE v.resume_id=? AND r.user_id=? AND (JSON_TYPE(r.draft) <> 'NULL' OR p.purchased_at IS NOT NULL)
                ORDER BY v.revision DESC LIMIT 100
                """, resume, user);
    }

    Path file(String job) {
        return store.resolve(UUID.fromString(job).toString() + ".pdf");
    }

    int validatePdf(String job, int maxPages) throws IOException {
        Path pdf = file(job);
        if (!Files.isRegularFile(pdf) || Files.size(pdf) > 20_000_000) throw new IOException("Missing or oversized PDF");
        try (PDDocument document = PDDocument.load(pdf.toFile())) {
            int pages = document.getNumberOfPages();
            if (pages > maxPages) throw new LayoutOverflow();
            if (pages < 1 || new PDFTextStripper().getText(document).isBlank())
                throw new IOException("Invalid PDF content or page count");
            for (var page : document.getPages()) {
                var box = page.getMediaBox();
                if (Math.abs(box.getWidth() - 595.28) > 2 || Math.abs(box.getHeight() - 841.89) > 2) {
                    throw new IOException("Invalid PDF dimensions");
                }
            }
            return pages;
        }
    }

    void recordResult(String job, String state) throws IOException {
        UUID.fromString(job);
        if ("PROCESSING".equals(state)) {
            db.update("UPDATE mp_pdf_job SET state='PROCESSING' WHERE id=? AND state='QUEUED'", job);
            return;
        }
        if (!"COMPLETED".equals(state) && !"FAILED".equals(state)) return;
        var rows = db.queryForList("""
                SELECT v.snapshot FROM mp_pdf_job j JOIN mp_resume_version v ON j.version_id=v.id
                WHERE j.id=? AND j.state IN ('QUEUED','PROCESSING')
                """, job);
        if (rows.isEmpty()) return;
        Integer pages = null;
        String failureReason = "FAILED".equals(state) ? "RENDER_FAILED" : null;
        if ("COMPLETED".equals(state)) {
            JsonNode profile = json.readTree(rows.get(0).get("snapshot").toString());
            try {
                pages = validatePdf(job, pageLimit(profile));
            } catch (LayoutOverflow overflow) {
                state = "FAILED";
                failureReason = "PAGE_LIMIT";
            } catch (IOException invalid) {
                state = "FAILED";
                failureReason = "INVALID_PDF";
            }
        }
        db.update("UPDATE mp_pdf_job SET state=?, pages=?, failure_reason=? WHERE id=? AND state IN ('QUEUED','PROCESSING')",
                state, pages, failureReason, job);
    }

    void purchase(long user, String job) throws IOException {
        var row = status(user, job);
        if (!"COMPLETED".equals(row.get("state"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "The PDF is still unavailable.");
        validatePdf(job, ((Number) row.get("pages")).intValue());
        String version = row.get("version_id").toString();
        transactions.executeWithoutResult(tx -> {
            db.queryForObject("SELECT id FROM user WHERE id=? FOR UPDATE", Long.class, user);
            if (db.queryForObject("SELECT COUNT(*) FROM mp_resume_purchase WHERE version_id=?", Integer.class, version) > 0) return;
            Integer active = db.queryForObject("""
                    SELECT IF(JSON_TYPE(r.draft) = 'NULL', 0, 1)
                    FROM mp_resume r JOIN mp_resume_version v ON v.resume_id=r.id WHERE v.id=? FOR UPDATE
                    """, Integer.class, version);
            if (active == null || active == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This draft was removed.");
            }
            int charged = db.update("""
                    UPDATE credits SET credit_available=credit_available-1, credit_used=COALESCE(credit_used,0)+1
                    WHERE user_id=? AND credit_available>=1 ORDER BY id LIMIT 1
                    """, user);
            if (charged != 1) throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "One credit is required.");
            db.update("INSERT INTO mp_resume_purchase(version_id) VALUES(?)", version);
        });
    }

    byte[] download(long user, String job) throws IOException {
        var row = status(user, job);
        if (!"COMPLETED".equals(row.get("state")) || row.get("purchased_at") == null)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Purchase this version to download it.");
        Path artifact = file(job);
        if (!Files.isRegularFile(artifact)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This PDF is unavailable.");
        byte[] pdf = Files.readAllBytes(artifact);
        db.update("INSERT INTO mp_resume_download(version_id) VALUES(?)", row.get("version_id"));
        return pdf;
    }

    byte[] printPreview(long user, String job) throws IOException {
        var row = status(user, job);
        if (!"COMPLETED".equals(row.get("state"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The PDF is still unavailable.");
        }
        Path pdf = file(job);
        if (!Files.isRegularFile(pdf)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The PDF is unavailable.");
        }
        try (var document = PDDocument.load(pdf.toFile());
                var output = new java.io.ByteArrayOutputStream()) {
            for (var page : document.getPages()) {
                try (var content = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page,
                        org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND, true, true)) {
                    var state = new org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState();
                    state.setNonStrokingAlphaConstant(0.16f);
                    content.setGraphicsStateParameters(state);
                    content.beginText();
                    content.setNonStrokingColor(java.awt.Color.DARK_GRAY);
                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 85);
                    content.setTextMatrix(org.apache.pdfbox.util.Matrix.getRotateInstance(Math.PI / 4, 150, 250));
                    content.showText("PREVIEW");
                    content.endText();
                }
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    Map<String, Object> analyzePrint(long user, String job) throws IOException {
        var row = status(user, job);
        if (!"COMPLETED".equals(row.get("state"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Prepare the PDF first.");
        }
        Path pdf = file(job);
        if (!Files.isRegularFile(pdf)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String stored = db.queryForObject("SELECT snapshot FROM mp_resume_version WHERE id=?", String.class, row.get("version_id"));
        try (var document = PDDocument.load(pdf.toFile())) {
            return ResumeReadability.inspect(document, json.readTree(stored));
        }
    }

    private static class LayoutOverflow extends IOException {}

    public record Draft(String title, JsonNode profile, long revision) {}
}
