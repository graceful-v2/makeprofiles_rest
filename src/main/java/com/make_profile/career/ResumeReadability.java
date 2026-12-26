package com.make_profile.career;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

final class ResumeReadability {
    private ResumeReadability() {}

    static Map<String, Object> inspect(PDDocument document, JsonNode profile) throws IOException {
        var stripper = new PDFTextStripper() {
            int outside;
            @Override protected void processTextPosition(TextPosition value) {
                if (value.getXDirAdj() < -1 || value.getYDirAdj() < -1 ||
                        value.getXDirAdj() + value.getWidthDirAdj() > value.getPageWidth() + 1 ||
                        value.getYDirAdj() > value.getPageHeight() + 1) outside++;
                super.processTextPosition(value);
            }
        };
        String text = stripper.getText(document);
        String normalized = normalize(text);
        var checks = new ArrayList<Map<String, Object>>();
        check(checks, "Selectable text", !normalized.isBlank());
        check(checks, "A4 page dimensions", a4(document));
        check(checks, "Text positioned within the page", stripper.outside == 0);
        check(checks, "Candidate name is extractable", includes(normalized, profile.path("name").asText()));
        for (String field : List.of("email", "mobileNumber")) {
            if (!profile.path(field).asText().isBlank()) check(checks, field.equals("email") ?
                    "Email is extractable" : "Phone is extractable", includes(normalized, profile.path(field).asText()));
        }
        var lines = new HashSet<String>();
        long duplicate = text.lines().map(ResumeReadability::normalize)
                .filter(line -> line.length() > 50 && !lines.add(line)).count();
        check(checks, "No repeated long lines", duplicate == 0);
        return Map.of("checks", checks, "pages", document.getNumberOfPages(),
                "outsideCharacters", stripper.outside, "repeatedLines", duplicate);
    }

    private static boolean a4(PDDocument document) {
        if (document.getNumberOfPages() == 0) return false;
        for (var page : document.getPages()) {
            var box = page.getMediaBox();
            if (Math.abs(box.getWidth() - 595.28) > 2 || Math.abs(box.getHeight() - 841.89) > 2) return false;
        }
        return true;
    }

    static boolean includes(String normalized, String value) {
        String wanted = normalize(value);
        return !wanted.isEmpty() && normalized.contains(wanted);
    }

    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static void check(List<Map<String, Object>> checks, String label, boolean passed) {
        checks.add(Map.of("label", label, "passed", passed));
    }
}
