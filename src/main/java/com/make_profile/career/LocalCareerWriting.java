package com.make_profile.career;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Deterministic drafting from supplied facts. Suggestions remain editable by the applicant. */
final class LocalCareerWriting {
    private static final ObjectMapper JSON = new ObjectMapper();
    private LocalCareerWriting() {}

    static String suggest(String operation, String context) {
        String raw = context == null ? "" : context.strip();
        JsonNode facts = null;
        String remainder = raw;
        // The editor sends a JSON facts object, optionally followed by user instructions.
        if (raw.startsWith("{")) {
            try {
                int end = raw.indexOf('\n');
                String first = end < 0 ? raw : raw.substring(0, end);
                facts = JSON.readTree(first);
                if (facts != null && facts.isObject()) remainder = end < 0 ? "" : raw.substring(end + 1).strip();
            } catch (Exception ignored) { /* plain text remains available */ }
        }
        String role = field(facts, "targetRole");
        if (role.isEmpty()) role = field(facts, "role");
        String existing = field(facts, "text");
        String summary = field(facts, "summary");
        String skills = field(facts, "skills");
        String op = operation.toLowerCase(Locale.ROOT);
        switch (op) {
            case "summary":
            case "headline":
            case "career objective":
                if (!existing.isBlank()) return clean(existing);
                if (!summary.isBlank() && op.equals("summary")) return clean(summary);
                if (role.isBlank() && skills.isBlank()) throw insufficient("Add a target role or skills first.");
                if (op.equals("headline")) return role.isBlank() ? skills : role + (skills.isBlank() ? "" : " | " + skills);
                if (op.equals("career objective")) {
                    return role.isBlank() ? "Seeking an opportunity to apply skills in " + skills + "."
                            : "Seeking a " + role + " opportunity" + (skills.isBlank() ? "." : " to apply skills in " + skills + ".");
                }
                return (role.isBlank() ? "" : role + ". ") +
                        (skills.isBlank() ? "" : "Skills include " + skills + ".");
            case "improve":
            case "correct grammar":
            case "shorten":
            case "expand":
                String source = !existing.isBlank() ? existing : !summary.isBlank() ? summary : remainder;
                if (source.isBlank()) throw insufficient("Enter the text you want to edit first.");
                String cleaned = clean(source);
                if (op.equals("shorten")) {
                    String[] sentences = cleaned.split("(?<=[.!?])\\s+");
                    return String.join(" ", java.util.Arrays.copyOf(sentences, Math.min(2, sentences.length)));
                }
                // No new duties or outcomes are inferred when expanding text.
                return cleaned;
            case "skill questions":
                return "Which tools or methods do you use for " + (role.isBlank() ? "your work" : role) +
                        "? Which of these can you demonstrate with a project or example? " +
                        "Are there relevant certifications you actually hold?";
            case "cover letter":
                if (role.isBlank() && remainder.isBlank()) throw insufficient("Add a target role or job description first.");
                return "Dear Hiring Team,\n\nI am applying" + (role.isBlank() ? " for the advertised position" : " for the " + role + " role") +
                        ". " + (skills.isBlank() ? "[Add a relevant, verified example of your experience.]" :
                        "My skills include " + skills + ". [Add a relevant example of how you used them.]") +
                        "\n\nThank you for considering my application.\n\n[Your name]";
            case "interview questions":
                return "1. What experience best prepares you for " + (role.isBlank() ? "this role" : role) +
                        "?\n2. Describe a challenge you faced and how you approached it.\n3. How did you verify the result?";
            case "interview feedback":
                return "Review your answer for a clear situation, your own action, and the verified result. Add any missing details and practise again.";
            case "tailor resume":
                return "Compare the job requirements with your actual skills and experience. Move relevant evidence higher and remove unrelated details.";
            case "linkedin":
            case "career guidance":
                if (role.isBlank() && skills.isBlank()) throw insufficient("Add a target role or skills first.");
                return (role.isBlank() ? "Skills profile" : role) + (skills.isBlank() ? "" : " | " + skills) +
                        (op.equals("career guidance") ? "\nReview roles matching these skills and identify gaps from actual job descriptions." : "");
            default:
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported writing operation.");
        }
    }

    private static String field(JsonNode facts, String key) {
        return facts == null ? "" : facts.path(key).asText("").strip();
    }

    private static String clean(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String value = line.strip().replaceAll("\\s+", " ").replaceAll("\\s+([,.;:!?])", "$1");
            if (!value.isEmpty()) lines.add(value);
        }
        return String.join("\n", lines);
    }

    private static ResponseStatusException insufficient(String message) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
