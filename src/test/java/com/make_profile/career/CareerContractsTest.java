package com.make_profile.career;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.make_profile.configuration.PasswordEncryptor;
import com.make_profile.dto.user.UserDto;
import com.make_profile.security.JwtUtil;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class CareerContractsTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void summaryWritingRequestsReadyToUseTextForSparseInput() {
        String instructions = CareerToolsController.writingInstructions("Summary");
        assertTrue(instructions.contains("ready-to-use"));
        assertTrue(instructions.contains("only a job title"));
        assertTrue(instructions.contains("Do not ask questions"));
        assertTrue(instructions.contains("Never invent"));
    }

    @Test
    void skillDiscoveryStillRequestsQuestions() {
        assertTrue(CareerToolsController.writingInstructions("Skill questions")
                .contains("Ask concise questions"));
        assertTrue(CareerToolsController.writingInstructions("Career objective")
                .contains("return usable wording"));
    }

    @Test
    void passwordHashesVerifyAndStayOutOfResponses() throws Exception {
        var passwords = new PasswordEncryptor();
        String hash = passwords.encryptPassword("fictional password");
        assertTrue(passwords.matches("fictional password", hash));
        assertFalse(passwords.matches("different password", hash));
        assertFalse(passwords.isLegacy(hash));
        var user = new UserDto();
        user.setPassword(hash);
        assertFalse(json.writeValueAsString(user).contains("password"));
    }

    @Test
    void verifiesApplicationIssuedTokenWithConfiguredKey() {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        var tokens = new JwtUtil(Base64.getEncoder().encodeToString(key));
        assertEquals("fixture@example.invalid", tokens.extractUsername(tokens.generateToken("fixture@example.invalid")));
        assertThrows(io.jsonwebtoken.JwtException.class, () -> tokens.extractUsername("invalid"));
    }

    @Test
    void normalizesAuthorizedJobFixture() throws Exception {
        var rows = AuthorizedJobFeed.normalize(json.readTree("""
                {"jobs":[{"id":123,"title":"Engineer","location":{"name":"Chennai"},
                "absolute_url":"https://employer.example.invalid/123"}]}
                """));
        assertEquals(1, rows.size());
        assertEquals("Chennai", rows.get(0).location());
        assertEquals("123", rows.get(0).id());
    }

    @Test
    void invalidFeedCannotExpireExistingListings() throws Exception {
        var malformed = json.readTree("{\"jobs\":[{\"id\":123,\"title\":\"Engineer\",\"absolute_url\":\"file:///cache\"}]}");
        assertThrows(java.io.IOException.class, () -> AuthorizedJobFeed.normalize(malformed));
    }

    @Test
    void completenessAndJobTermsAreSeparate() {
        var tools = new CareerToolsController(null, null,
                new org.springframework.boot.web.client.RestTemplateBuilder(), "", "");
        var result = tools.analyze(new CareerToolsController.Analysis(true, false, false, "", "Java", "Java and SQL"));
        assertEquals(40L, result.get("qualityScore"));
        assertEquals(java.util.List.of("java"), result.get("matchingTerms"));
        assertEquals(java.util.List.of("sql"), result.get("unmatchedTerms"));
    }
    @Test
    void parsesEveryCheckedInFreeMarkerTemplate() throws Exception {
        var config = new freemarker.template.Configuration(freemarker.template.Configuration.VERSION_2_3_32);
        config.setClassLoaderForTemplateLoading(getClass().getClassLoader(), "/resume-templates");
        var resolver = new org.springframework.core.io.support.PathMatchingResourcePatternResolver();
        var templates = resolver.getResources("classpath:/resume-templates/*.ftl");
        assertTrue(templates.length >= 65);
        for (var template : templates) assertNotNull(config.getTemplate(template.getFilename()));
    }

    @Test
    void pdfValidationChecksDimensionsAndRejectsExtraPages() throws Exception {
        var store = java.nio.file.Files.createTempDirectory("makeprofiles-pdf-fixture");
        String id = java.util.UUID.randomUUID().toString();
        var file = store.resolve(id + ".pdf");
        var service = new ResumeWorkspace(null, null, null, json, null, null, store.toString(), false);
        try (var doc = new org.apache.pdfbox.pdmodel.PDDocument()) {
            for (int index = 0; index < 2; index++) {
                var page = new org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle.A4);
                doc.addPage(page);
                try (var content = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, page)) {
                    content.beginText();
                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                    content.newLineAtOffset(50, 500);
                    content.showText("Fixture resume");
                    content.endText();
                }
            }
            doc.save(file.toFile());
            assertEquals(2, service.validatePdf(id, 2));
            assertThrows(java.io.IOException.class, () -> service.validatePdf(id, 1));
        } finally {
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(store);
        }
    }
    @Test
    void normalizesOnlyConfiguredApifyDatasetRows() throws Exception {
        var item = json.readTree("""
                [{"id":"test-55","title":"Engineer","company":"Fixture employer","location":"Chennai",
                  "applicationUrl":"https://employer.example.invalid/apply","skills":"Java, SQL"}]
                """);
        assertEquals("Fixture employer", AuthorizedJobFeed.normalizeDataset(item, 1).get(0).company());
        assertThrows(java.io.IOException.class, () -> AuthorizedJobFeed.normalizeDataset(item, 0));
    }
}