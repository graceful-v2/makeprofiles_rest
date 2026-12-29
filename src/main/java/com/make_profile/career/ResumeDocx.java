package com.make_profile.career;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;

/** Editable export of a purchased resume snapshot. */
final class ResumeDocx {
    private ResumeDocx() {}

    static byte[] render(JsonNode p) throws IOException {
        try (var doc = new XWPFDocument(); var out = new ByteArrayOutputStream()) {
            paragraph(doc, p.path("name").asText(), true, 20);
            fields(doc, p, "email", "mobileNumber", "address", "linkedIn");
            section(doc, "Summary", p.path("summary").asText(), p.path("careerObjective").asText());
            if (!p.path("fresher").asBoolean()) {
                for (JsonNode e : p.path("experiences")) {
                    section(doc, "Experience", join(e, "role", "companyName"),
                            join(e, "experienceYearStartDate", "experienceYearEndDate"),
                            e.path("responsibilities").asText());
                }
            }
            for (JsonNode e : p.path("qualification"))
                section(doc, "Education", join(e, "department", "institutionName", "qualificationEndYear"));
            section(doc, "Skills", p.path("skills").asText(), p.path("languagesKnown").asText());
            for (JsonNode e : p.path("collegeProject"))
                section(doc, "Projects", join(e, "collegeProjectName", "collegeProjectSkills"), e.path("collegeProjectDescription").asText());
            for (JsonNode e : p.path("certificates"))
                section(doc, "Certifications", join(e, "courseName", "courseStartDate", "courseEndDate"));
            for (JsonNode e : p.path("achievements"))
                section(doc, "Achievements", join(e, "achievementsName", "achievementsDate"));
            doc.write(out);
            return out.toByteArray();
        }
    }

    private static void fields(XWPFDocument doc, JsonNode p, String... keys) {
        String value = join(p, keys);
        if (!value.isBlank()) paragraph(doc, value, false, 11);
    }

    private static String join(JsonNode p, String... keys) {
        var values = new java.util.ArrayList<String>();
        for (String key : keys) {
            String value = p.path(key).asText().strip();
            if (!value.isBlank()) values.add(value);
        }
        return String.join(" | ", values);
    }

    private static void section(XWPFDocument doc, String title, String... lines) {
        boolean present = java.util.Arrays.stream(lines).anyMatch(s -> s != null && !s.isBlank());
        if (!present) return;
        paragraph(doc, title, true, 14);
        for (String line : lines) if (line != null && !line.isBlank()) paragraph(doc, line, false, 11);
    }

    private static void paragraph(XWPFDocument doc, String text, boolean bold, int size) {
        if (text == null || text.isBlank()) return;
        XWPFParagraph paragraph = doc.createParagraph();
        var run = paragraph.createRun();
        run.setBold(bold);
        run.setFontSize(size);
        String[] lines = text.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) run.addBreak();
            run.setText(lines[i]);
        }
    }
}
