package com.make_profile.career;

import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.make_profile.exception.MakeProfileException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/career/resumes")
public class ResumeWorkspaceController {
    private final ResumeWorkspace resumes;

    public ResumeWorkspaceController(ResumeWorkspace resumes) { this.resumes = resumes; }

    @GetMapping
    public List<Map<String, Object>> list(Principal user) { return resumes.list(resumes.owner(user.getName())); }

    @PostMapping
    public Map<String, Object> create(Principal user, @RequestBody ResumeWorkspace.Draft draft) {
        return resumes.create(resumes.owner(user.getName()), draft);
    }

    @GetMapping("/{id}")
    public Map<String, Object> load(Principal user, @PathVariable String id) {
        return resumes.load(resumes.owner(user.getName()), id);
    }

    @PutMapping("/{id}")
    public Map<String, Object> save(Principal user, @PathVariable String id, @RequestBody ResumeWorkspace.Draft draft) {
        return resumes.save(resumes.owner(user.getName()), id, draft);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Principal user, @PathVariable String id, @RequestParam long revision) {
        resumes.delete(resumes.owner(user.getName()), id, revision);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/download-credits")
    public Map<String, Long> credits(Principal user) {
        return Map.of("available", resumes.availableCredits(resumes.owner(user.getName())));
    }

    @PostMapping("/preview")
    public Map<String, String> preview(Principal user, @RequestBody JsonNode profile) throws IOException, MakeProfileException {
        return Map.of("html", resumes.preview(resumes.owner(user.getName()), user.getName(), profile));
    }

    @PostMapping("/{id}/generate")
    public Map<String, Object> generate(Principal user, @PathVariable String id, @RequestParam(required = false) Long revision) throws IOException, MakeProfileException {
        return resumes.enqueue(resumes.owner(user.getName()), user.getName(), id, revision);
    }

    @GetMapping("/{id}/versions")
    public List<Map<String, Object>> versions(Principal user, @PathVariable String id) {
        return resumes.versions(resumes.owner(user.getName()), id);
    }

    @GetMapping("/jobs/{id}")
    public Map<String, Object> status(Principal user, @PathVariable String id) {
        return resumes.status(resumes.owner(user.getName()), id);
    }

    @PostMapping("/jobs/{id}/purchase")
    public ResponseEntity<Void> purchase(Principal user, @PathVariable String id) throws IOException {
        resumes.purchase(resumes.owner(user.getName()), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/jobs/{id}/restore")
    public Map<String, Object> restore(Principal user, @PathVariable String id) throws IOException, MakeProfileException {
        return resumes.restorePurchasedPdf(resumes.owner(user.getName()), user.getName(), id);
    }

    @GetMapping("/jobs/{id}/download")
    public ResponseEntity<byte[]> download(Principal user, @PathVariable String id) throws IOException {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "attachment; filename=resume.pdf")
                .header("Cache-Control", "no-store")
                .body(resumes.download(resumes.owner(user.getName()), id));
    }

    @GetMapping("/jobs/{id}/preview")
    public ResponseEntity<byte[]> printPreview(Principal user, @PathVariable String id) throws IOException {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "inline; filename=preview.pdf")
                .header("Cache-Control", "no-store")
                .body(resumes.printPreview(resumes.owner(user.getName()), id));
    }

    @GetMapping("/jobs/{id}/analysis")
    public Map<String, Object> analyzePrint(Principal user, @PathVariable String id) throws IOException {
        return resumes.analyzePrint(resumes.owner(user.getName()), id);
    }
    @org.springframework.beans.factory.annotation.Autowired
    private com.make_profile.service.openai.ResumeDetailsAiService extractor;

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public com.make_profile.dto.candidates.CandidateDto importResume(Principal user,
            @RequestParam("resume") org.springframework.web.multipart.MultipartFile file) throws IOException {
        resumes.owner(user.getName());
        String name = java.util.Objects.toString(file.getOriginalFilename(), "").toLowerCase(java.util.Locale.ROOT);
        if (file.isEmpty() || file.getSize() > 5_000_000 || !(name.endsWith(".pdf") || name.endsWith(".docx")))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Choose a PDF or DOCX under 5 MB.");
        byte[] magic;
        try (var stream = file.getInputStream()) { magic = stream.readNBytes(5); }
        boolean pdf = java.util.Arrays.equals(magic, new byte[]{'%', 'P', 'D', 'F', '-'});
        boolean docx = magic.length == 5 && magic[0] == 'P' && magic[1] == 'K' && magic[2] == 3 && magic[3] == 4;
        if (!(name.endsWith(".pdf") && pdf || name.endsWith(".docx") && docx))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "The selected file does not match its extension.");
        var extracted = extractor.getResumeDetailsFromOpenAiForCandidate(file);
        if (extracted == null)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                    "We could not extract this resume. You can enter your details manually.");
        extracted.setId(null);
        return extracted;
    }
}
