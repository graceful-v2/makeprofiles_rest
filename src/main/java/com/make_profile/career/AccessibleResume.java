package com.make_profile.career;

import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

final class AccessibleResume {
    static final String NAME = "Accessible";
    static final Map<String, String> SECTIONS = new LinkedHashMap<>();
    static {
        SECTIONS.put("summary", "Summary");
        SECTIONS.put("experience", "Experience");
        SECTIONS.put("education", "Education");
        SECTIONS.put("skills", "Skills");
        SECTIONS.put("projects", "Projects");
        SECTIONS.put("certifications", "Certifications");
        SECTIONS.put("achievements", "Achievements");
    }

    private AccessibleResume() {}

    static String render(JsonNode profile) {
        var design = profile.path("design");
        String font = switch (design.path("font").asText()) {
            case "serif" -> "Georgia,serif";
            case "mono" -> "Consolas,monospace";
            default -> "Arial,sans-serif";
        };
        String color = design.path("color").asText("#17354a");
        if (!color.matches("#[0-9a-fA-F]{6}")) color = "#17354a";
        String photo = design.path("photo").asText();
        if (!photo.isEmpty() && (photo.length() > 100_000 ||
                !photo.matches("data:image/(jpeg|png);base64,[A-Za-z0-9+/=]+"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a JPEG or PNG profile photo.");
        }
        Document doc = Document.createShell("");
        doc.selectFirst("html").attr("lang", "en");
        doc.head().appendElement("meta").attr("charset", "UTF-8");
        doc.head().appendElement("style").appendText("""
                @page { size:A4; margin:14mm }
                body { margin:0; font:11pt/1.36 %s; color:#171f27; overflow-wrap:anywhere }
                header { margin-bottom:12pt }
                h1 { font-size:23pt; margin:0 0 3pt }
                h2 { font-size:13pt; margin:9pt 0 3pt; border-bottom:1px solid #dbe1e7 }
                h1,h2 { color:%s }
                h3 { font-size:11pt; margin:5pt 0 1pt; break-after:avoid }
                p { margin:0 0 4pt; white-space:pre-line }
                ul { margin:3pt 0; padding-left:20pt }
                li { white-space:pre-line }
                img { width:22mm; height:22mm; object-fit:cover; float:right; margin-left:8pt }
                @media screen { body { padding:6%% } }
                """.formatted(font, color));
        Element header = doc.body().appendElement("header");
        if (!photo.isEmpty()) header.appendElement("img").attr("src", photo).attr("alt", "Profile photo");
        header.appendElement("h1").text(profile.path("name").asText());
        addText(header, "p", profile, "email", "mobileNumber", "address", "linkedIn");
        var order = new java.util.LinkedHashSet<String>();
        design.path("order").forEach(section -> { if (SECTIONS.containsKey(section.asText())) order.add(section.asText()); });
        order.addAll(SECTIONS.keySet());
        var hidden = new java.util.HashSet<String>();
        design.path("hidden").forEach(section -> hidden.add(section.asText()));
        Element main = doc.body().appendElement("main");
        for (String key : order) {
            if (hidden.contains(key)) continue;
            Element section = main.appendElement("section");
            switch (key) {
                case "summary" -> {
                    addText(section, "p", profile, "summary");
                    addText(section, "p", profile, "careerObjective");
                }
                case "experience" -> {
                    if (!profile.path("fresher").asBoolean()) for (JsonNode entry : profile.path("experiences")) {
                        addText(section, "h3", entry, "role", "companyName");
                        addText(section, "p", entry, "experienceYearStartDate", "experienceYearEndDate");
                        details(section, entry.path("responsibilities").asText(), design.path("bulletStyle").asText());
                    }
                }
                case "education" -> records(section, profile.path("qualification"), "institutionName", "department", "qualificationEndYear");
                case "skills" -> addText(section, "p", profile, "skills", "languagesKnown");
                case "projects" -> records(section, profile.path("collegeProject"), "collegeProjectName", "collegeProjectSkills", "collegeProjectDescription");
                case "certifications" -> records(section, profile.path("certificates"), "courseName", "courseEndDate");
                case "achievements" -> records(section, profile.path("achievements"), "achievementsName", "achievementsDate");
                default -> throw new IllegalStateException("Unknown resume section");
            }
            if (section.children().isEmpty()) section.remove();
            else section.prependElement("h2").text(SECTIONS.get(key));
        }
        return doc.outerHtml();
    }

    private static void details(Element parent, String source, String type) {
        if (source.isBlank()) return;
        if (!"bullets".equals(type) && !"numbered".equals(type)) {
            parent.appendElement("p").text(source);
            return;
        }
        Element list = parent.appendElement("numbered".equals(type) ? "ol" : "ul");
        source.lines().map(String::strip).filter(line -> !line.isEmpty()).forEach(line -> list.appendElement("li").text(line));
    }

    private static void records(Element parent, JsonNode rows, String... fields) {
        for (JsonNode row : rows) addText(parent, "p", row, fields);
    }

    private static void addText(Element parent, String tag, JsonNode data, String... fields) {
        var parts = new java.util.ArrayList<String>();
        for (String field : fields) {
            String value = data.path(field).asText().strip();
            if (!value.isBlank()) parts.add(value);
        }
        if (!parts.isEmpty()) parent.appendElement(tag).text(String.join(" · ", parts));
    }
}
