package com.make_profile.career;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class LocalResumeFeaturesTest {
    private final LocalResumeImporter importer = new LocalResumeImporter("");

    @Test void readsTextPdfWithoutExternalServices() throws Exception {
        try (var pdf = new PDDocument(); var out = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            try (var stream = new PDPageContentStream(pdf, page)) {
                stream.beginText();
                stream.setFont(PDType1Font.HELVETICA, 12);
                stream.newLineAtOffset(50, 700);
                stream.showText("Alex Smith");
                stream.newLineAtOffset(0, -20);
                stream.showText("Skills");
                stream.newLineAtOffset(0, -20);
                stream.showText("Java, SQL");
                stream.endText();
            }
            pdf.save(out);
            var result = importer.read(new MockMultipartFile("resume", "cv.pdf", "application/pdf", out.toByteArray()));
            assertEquals("Alex Smith", result.get("name"));
            assertEquals("Java, SQL", result.get("skills"));
        }
    }

    @Test void readsDocxAndExportsEditableDocument() throws Exception {
        var profile = new ObjectMapper().readTree("""
                {"name":"Alex Smith","email":"alex@example.com","summary":"Java developer",
                 "skills":"Java, SQL","fresher":true}
                """);
        byte[] bytes = ResumeDocx.render(profile);
        try (var doc = new XWPFDocument(new java.io.ByteArrayInputStream(bytes));
             var extractor = new XWPFWordExtractor(doc)) {
            assertTrue(extractor.getText().contains("Java, SQL"));
        }
        var fields = importer.read(new MockMultipartFile("resume", "cv.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", bytes));
        assertEquals("Alex Smith", fields.get("name"));
        assertEquals("alex@example.com", fields.get("email"));
    }

    @Test void rejectsMismatchedFilesAndUnconfiguredScans() throws Exception {
        assertThrows(ResponseStatusException.class, () -> importer.read(new MockMultipartFile(
                "resume", "cv.pdf", "application/pdf", "not a pdf".getBytes(StandardCharsets.UTF_8))));
        try (var pdf = new PDDocument(); var out = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            pdf.save(out);
            assertThrows(ResponseStatusException.class, () -> importer.read(
                    new MockMultipartFile("resume", "scan.pdf", "application/pdf", out.toByteArray())));
        }
    }

    @Test void writesOnlySuppliedFactsAndKeepsAmbiguousHistory() {
        String text = LocalCareerWriting.suggest("Summary", "{\"targetRole\":\"Developer\",\"skills\":\"Java, SQL\"}");
        assertTrue(text.contains("Developer"));
        assertTrue(text.contains("Java, SQL"));
        assertThrows(ResponseStatusException.class, () -> LocalCareerWriting.suggest("Summary", "{}"));
        var fields = LocalResumeImporter.parse("Alex Smith\nExperience\nDeveloper | Acme | 2020 - 2023\nBuilt reports\nEducation\nBSc | College | 2020");
        assertEquals(1, ((java.util.List<?>) fields.get("experiences")).size());
        assertEquals(1, ((java.util.List<?>) fields.get("qualification")).size());
    }
}
