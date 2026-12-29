package com.make_profile.career;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Extracts only text supplied by the applicant. No document is sent to an external service. */
@Service
class LocalResumeImporter {
    static final int MAX_CHARS = 120_000;
    private final String tesseract;

    LocalResumeImporter(@Value("${MAKEPROFILES_TESSERACT:}") String tesseract) {
        this.tesseract = tesseract;
    }

    Map<String, Object> read(MultipartFile file) {
        String name = java.util.Objects.toString(file.getOriginalFilename(), "").toLowerCase(Locale.ROOT);
        if (file.isEmpty() || file.getSize() > 5_000_000 || !(name.endsWith(".pdf") || name.endsWith(".docx")))
            throw bad("Choose a PDF or DOCX under 5 MB.");
        try {
            byte[] bytes = file.getBytes();
            String text;
            if (name.endsWith(".pdf")) {
                if (bytes.length < 5 || !new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"))
                    throw bad("The file does not match its PDF extension.");
                try (var pdf = PDDocument.load(bytes)) {
                    if (pdf.isEncrypted() || pdf.getNumberOfPages() > 30)
                        throw bad("Use an unencrypted PDF with no more than 30 pages.");
                    text = new PDFTextStripper().getText(pdf);
                    if (text.isBlank()) text = ocr(pdf);
                }
            } else {
                if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4)
                    throw bad("The file does not match its DOCX extension.");
                try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes));
                     var extractor = new XWPFWordExtractor(doc)) {
                    text = extractor.getText();
                }
            }
            if (text.length() > MAX_CHARS) throw bad("This resume contains too much text.");
            if (text.isBlank()) throw bad("No readable text was found. Try a text-based PDF or DOCX.");
            return parse(text);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw bad("We could not read this document. Try a valid, unencrypted PDF or DOCX.");
        }
    }

    private String ocr(PDDocument pdf) throws IOException {
        if (tesseract.isBlank() || !Path.of(tesseract).isAbsolute() || !Files.isRegularFile(Path.of(tesseract)))
            throw bad("This is a scanned PDF. Local OCR is not configured; upload a text PDF or DOCX.");
        if (pdf.getNumberOfPages() > 3) throw bad("Scanned PDFs must have at most 3 pages.");
        Path dir = Files.createTempDirectory("makeprofiles-ocr-");
        Path image = dir.resolve("page.png"), output = dir.resolve("text.txt");
        try {
            var renderer = new PDFRenderer(pdf);
            var result = new StringBuilder();
            for (int i = 0; i < pdf.getNumberOfPages(); i++) {
                var box = pdf.getPage(i).getMediaBox();
                if (box.getWidth() <= 0 || box.getHeight() <= 0 ||
                        box.getWidth() > 1500 || box.getHeight() > 1500)
                    throw bad("Scanned page dimensions are too large.");
                ImageIO.write(renderer.renderImageWithDPI(i, 120, ImageType.RGB), "png", image.toFile());
                Process process = new ProcessBuilder(tesseract, image.toString(), "stdout", "-l", "eng")
                        .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try {
                    if (!process.waitFor(25, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        throw bad("Local OCR timed out. Try a text-based document.");
                    }
                    if (process.exitValue() != 0) throw bad("Local OCR could not read this document.");
                } catch (InterruptedException e) {
                    process.destroyForcibly();
                    Thread.currentThread().interrupt();
                    throw bad("Local OCR was interrupted.");
                }
                try (var stream = Files.newInputStream(output)) {
                    result.append(new String(stream.readNBytes(MAX_CHARS + 1), StandardCharsets.UTF_8)).append('\n');
                }
                if (result.length() > MAX_CHARS) throw bad("This resume contains too much text.");
            }
            return result.toString();
        } finally {
            Files.deleteIfExists(image);
            Files.deleteIfExists(output);
            Files.deleteIfExists(dir);
        }
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }

    private static final Pattern EMAIL = Pattern.compile("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE = Pattern.compile("(?<![\\w])\\+?\\d[\\d ()-]{8,}\\d(?![\\w])");
    private static final Pattern LINKEDIN = Pattern.compile("(?:https?://)?(?:www\\.)?linkedin\\.com/in/[A-Za-z0-9_%-]+/?", Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> HEADINGS = Map.ofEntries(
            Map.entry("summary", "summary"), Map.entry("professional summary", "summary"),
            Map.entry("profile", "summary"), Map.entry("about me", "summary"),
            Map.entry("career objective", "careerObjective"), Map.entry("objective", "careerObjective"),
            Map.entry("skills", "skills"), Map.entry("technical skills", "skills"),
            Map.entry("core skills", "skills"), Map.entry("key skills", "skills"),
            Map.entry("experience", "experience"), Map.entry("work experience", "experience"),
            Map.entry("professional experience", "experience"), Map.entry("employment history", "experience"),
            Map.entry("education", "education"), Map.entry("qualifications", "education"),
            Map.entry("certifications", "certificates"), Map.entry("certificates", "certificates"),
            Map.entry("projects", "projects"), Map.entry("languages", "languagesKnown"));

    static Map<String, Object> parse(String text) {
        var result = new LinkedHashMap<String, Object>();
        var sections = new LinkedHashMap<String, List<String>>();
        String section = "header";
        for (String raw : text.split("\\R")) {
            String line = raw.strip().replaceAll("^[•●▪]\\s*", "");
            if (line.isEmpty()) continue;
            String heading = line.toLowerCase(Locale.ROOT).replaceAll("[:\\s]+$", "");
            String next = HEADINGS.get(heading);
            if (next != null) { section = next; continue; }
            sections.computeIfAbsent(section, ignored -> new ArrayList<>()).add(line);
        }
        var header = sections.getOrDefault("header", List.of());
        String first = header.stream().filter(s -> !s.contains("@") && !s.toLowerCase(Locale.ROOT).contains("linkedin.com")
                && !s.matches(".*\\d.*") && s.length() <= 100).findFirst().orElse("");
        if (!first.isEmpty()) result.put("name", first);
        var email = EMAIL.matcher(text); if (email.find()) result.put("email", email.group());
        var phone = PHONE.matcher(String.join("\n", header)); if (phone.find()) result.put("mobileNumber", phone.group().strip());
        var linkedin = LINKEDIN.matcher(text); if (linkedin.find()) result.put("linkedIn", linkedin.group());
        for (String key : List.of("summary", "careerObjective", "skills", "languagesKnown")) {
            if (sections.containsKey(key)) result.put(key, String.join(key.equals("summary") || key.equals("careerObjective") ? " " : ", ", sections.get(key)));
        }
        // Split only explicit separators. Keep ambiguous text intact for applicant review.
        if (sections.containsKey("experience")) {
            var rows = new ArrayList<Map<String, Object>>();
            Map<String, Object> current = null;
            for (String line : sections.get("experience")) {
                String[] parts = line.split("\\s+\\|\\s+", -1);
                if (parts.length >= 2 && parts[0].length() <= 100 && parts[1].length() <= 120) {
                    current = new LinkedHashMap<>();
                    current.put("role", parts[0].strip());
                    current.put("companyName", parts[1].strip());
                    current.put("responsibilities", "");
                    current.put("experienceYearStartDate", "");
                    current.put("experienceYearEndDate", "");
                    current.put("currentlyWorking", false);
                    if (parts.length == 3) {
                        String[] dates = parts[2].split("\\s+(?:-|–|—|to)\\s+", 2);
                        current.put("experienceYearStartDate", dates[0].strip());
                        if (dates.length == 2) {
                            boolean present = dates[1].strip().matches("(?i)present|current|now");
                            current.put("currentlyWorking", present);
                            if (!present) current.put("experienceYearEndDate", dates[1].strip());
                        }
                    }
                    rows.add(current);
                } else {
                    if (current == null) {
                        current = new LinkedHashMap<>();
                        current.put("role", ""); current.put("companyName", "");
                        current.put("experienceYearStartDate", ""); current.put("experienceYearEndDate", "");
                        current.put("currentlyWorking", false); rows.add(current);
                    }
                    String previous = String.valueOf(current.getOrDefault("responsibilities", ""));
                    current.put("responsibilities", previous.isEmpty() ? line : previous + "\n" + line);
                }
            }
            result.put("experiences", rows);
            result.put("fresher", false);
            result.put("careerStage", "Experienced");
        }
        if (sections.containsKey("education")) {
            var rows = new ArrayList<Map<String, String>>();
            for (String line : sections.get("education")) {
                String[] parts = line.split("\\s+\\|\\s+", -1);
                rows.add(Map.of("department", parts[0].strip(),
                        "institutionName", parts.length > 1 ? parts[1].strip() : "",
                        "qualificationEndYear", parts.length > 2 ? parts[2].strip() : ""));
            }
            result.put("qualification", rows);
        }
        if (sections.containsKey("certificates")) {
            result.put("certificates", sections.get("certificates").stream()
                    .map(s -> Map.of("courseName", s, "courseStartDate", "", "courseEndDate", "")).toList());
        }
        if (sections.containsKey("projects")) {
            result.put("collegeProject", List.of(Map.of("collegeProjectName", "Imported projects",
                    "collegeProjectSkills", "", "collegeProjectDescription", String.join("\n", sections.get("projects")))));
        }
        return result;
    }
}
