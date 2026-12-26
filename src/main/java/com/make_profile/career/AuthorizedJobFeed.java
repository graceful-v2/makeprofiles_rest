package com.make_profile.career;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "makeprofiles.jobs-enabled", havingValue = "true")
public class AuthorizedJobFeed {
    private static final Logger LOG = LoggerFactory.getLogger(AuthorizedJobFeed.class);
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(7))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final String board;
    private final String company;
    private final int retentionHours;
    private final String dataset;
    private final String datasetToken;
    private final int datasetLimit;

    public AuthorizedJobFeed(JdbcTemplate db, TransactionTemplate transactions, ObjectMapper json,
            @Value("${MAKEPROFILES_GREENHOUSE_BOARD:}") String board,
            @Value("${MAKEPROFILES_GREENHOUSE_COMPANY:}") String company,
            @Value("${MAKEPROFILES_JOB_RETENTION_HOURS:48}") int retentionHours,
            @Value("${MAKEPROFILES_APIFY_DATASET:}") String dataset,
            @Value("${MAKEPROFILES_APIFY_TOKEN:}") String datasetToken,
            @Value("${MAKEPROFILES_APIFY_LIMIT:100}") int datasetLimit) {
        this.db = db;
        this.transactions = transactions;
        this.json = json;
        if ((!board.isBlank() && (!board.matches("[a-zA-Z0-9_-]{1,60}") || company.isBlank() || company.length() > 180))
                || (!dataset.isBlank() && (!dataset.matches("[a-zA-Z0-9_~-]{1,60}") || datasetToken.isBlank()))
                || datasetLimit < 1 || datasetLimit > 500 || retentionHours < 1 || retentionHours > 168)
            throw new IllegalArgumentException("Configure an authorized Greenhouse board, company and retention window");
        this.board = board;
        this.company = company;
        this.retentionHours = retentionHours;
        this.dataset = dataset;
        this.datasetToken = datasetToken;
        this.datasetLimit = datasetLimit;
    }

    @Scheduled(fixedDelayString = "${MAKEPROFILES_JOB_SYNC_INTERVAL_MS:3600000}", initialDelay = 5000)
    public void synchronize() {
        if (!board.isBlank()) refresh("Greenhouse / " + board,
                URI.create("https://boards-api.greenhouse.io/v1/boards/" + board + "/jobs"), false);
        if (!dataset.isBlank()) refresh("Apify / " + dataset,
                URI.create("https://api.apify.com/v2/datasets/" + dataset
                        + "/items?clean=true&format=json&limit=" + datasetLimit), true);
    }

    private void refresh(String source, URI endpoint, boolean apify) {
        try {
            var builder = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(15)).GET();
            if (apify) builder.header("Authorization", "Bearer " + datasetToken);
            var request = builder.build();
            var result = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            List<Listing> listings;
            try (var body = result.body()) {
                if (result.statusCode() != 200) throw new IOException("Unexpected feed response");
                byte[] bytes = body.readNBytes(2_000_001);
                if (bytes.length > 2_000_000) throw new IOException("Feed exceeds limit");
                JsonNode document = json.readTree(bytes);
                listings = apify ? normalizeDataset(document, datasetLimit) : normalize(document);
            }
            transactions.executeWithoutResult(tx -> {
                db.update("UPDATE mp_job_listing SET expires_at=CURRENT_TIMESTAMP WHERE source=?", source);
                for (Listing listing : listings) {
                    db.update("""
                            INSERT INTO mp_job_listing(external_id,source,title,company,location,skills,application_url,expires_at)
                            VALUES(?,?,?,?,?,?,?, TIMESTAMPADD(HOUR,?,CURRENT_TIMESTAMP))
                            ON DUPLICATE KEY UPDATE title=VALUES(title),company=VALUES(company),location=VALUES(location),
                            skills=VALUES(skills),application_url=VALUES(application_url),expires_at=VALUES(expires_at),verified_at=CURRENT_TIMESTAMP
                            """, listing.id, source, listing.title, apify ? listing.company : company, listing.location, listing.skills, listing.url, retentionHours);
                }
            });
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failed) {
            LOG.warn("Authorized job feed refresh failed. Keeping the previous cache through its configured expiry.");
        }
    }

    static List<Listing> normalize(JsonNode json) throws IOException {
        if (json == null || !json.path("jobs").isArray() || json.path("jobs").size() > 2000)
            throw new IOException("Invalid job feed");
        List<Listing> listings = new ArrayList<>();
        for (JsonNode job : json.path("jobs")) {
            String id = job.path("id").asText();
            String title = job.path("title").asText().strip();
            String location = job.path("location").path("name").asText().strip();
            String url = job.path("absolute_url").asText();
            if (!id.matches("[0-9]{1,24}") || title.isBlank() || title.length() > 240
                    || location.length() > 220 || url.length() > 1800) throw new IOException("Invalid job details");
            URI uri;
            try { uri = URI.create(url); } catch (IllegalArgumentException invalid) { throw new IOException("Invalid job URL"); }
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IOException("Invalid job URL");
            listings.add(new Listing(id, title, location, url, "", ""));
        }
        return listings;
    }

    static List<Listing> normalizeDataset(JsonNode content, int limit) throws IOException {
        if (content == null || !content.isArray() || content.size() > limit) throw new IOException("Invalid listing dataset");
        List<Listing> result = new ArrayList<>();
        for (JsonNode item : content) {
            String id = item.path("id").asText();
            String title = item.path("title").asText().strip();
            String company = item.path("company").asText().strip();
            String location = item.path("location").asText().strip();
            String url = item.path("applicationUrl").asText();
            String skills = item.path("skills").asText();
            if (!id.matches("[a-zA-Z0-9_.-]{1,150}") || title.isBlank() || title.length() > 240
                    || company.isBlank() || company.length() > 180 || location.length() > 220
                    || url.length() > 1800 || skills.length() > 8000) throw new IOException("Invalid listing");
            URI uri;
            try { uri = URI.create(url); } catch (IllegalArgumentException invalid) { throw new IOException("Invalid listing URL"); }
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IOException("Invalid listing URL");
            result.add(new Listing(id, title, location, url, company, skills));
        }
        return result;
    }

    record Listing(String id, String title, String location, String url, String company, String skills) {}
}
