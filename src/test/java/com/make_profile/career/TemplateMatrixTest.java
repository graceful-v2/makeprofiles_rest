package com.make_profile.career;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.make_profile.dto.candidates.CandidateDto;
import com.make_profile.service.impl.resume.CreateResumeTemplateTemplateServiceImpl;
import freemarker.template.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TemplateMatrixTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void accessibleDesignHonorsSectionStateAndEscapesText() throws Exception {
        var profile = json.readTree("""
                {"name":"Fixture <script>","summary":"Summary fixture",
                 "experiences":[{"role":"Fixture role","responsibilities":"First line\nSecond line"}],
                 "design":{"order":["experience","summary"],"hidden":["summary"],"bulletStyle":"numbered"}}
                """.replace("First line\nSecond line", "First line\\nSecond line"));
        var document = org.jsoup.Jsoup.parse(AccessibleResume.render(profile));
        assertEquals("Fixture <script>", document.selectFirst("h1").text());
        assertTrue(document.select("script").isEmpty());
        assertTrue(document.select("main").text().contains("Experience"));
        assertFalse(document.select("main").text().contains("Summary fixture"));
        assertEquals(2, document.select("ol li").size());
    }

    @Test
    void exportFixtureHtmlForEverySourceTemplate() throws Exception {
        var setting = System.getProperty("makeprofiles.matrixDir");
        org.junit.jupiter.api.Assumptions.assumeTrue(setting != null, "Set -Dmakeprofiles.matrixDir to export browser fixtures");
        Path directory = Files.createDirectories(Path.of(setting));
        var configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassLoaderForTemplateLoading(getClass().getClassLoader(), "/resume-templates");
        var renderer = new CreateResumeTemplateTemplateServiceImpl();
        ReflectionTestUtils.setField(renderer, "configuration", configuration);
        var ranges = new PathMatchingResourcePatternResolver().getResources("classpath:/resume-templates/*.ftl");
        var names = new ArrayList<String>();
        names.add("Accessible");
        for (var file : ranges) {
            String name = file.getFilename().replace(".ftl", "");
            if (name.matches("[A-Za-z][A-Za-z0-9]{0,49}") && !List.of("Fonts", "Additoinal_Details").contains(name)) names.add(name);
        }
        var cases = new ArrayList<Map<String,Object>>();
        for (String name : names.stream().sorted().toList()) {
            for (String scenario : List.of("minimal", "experienced", "overflow")) {
                var profile = json.createObjectNode().put("name", "Morgan Fixture").put("email", "morgan@example.invalid")
                        .put("mobileNumber", "1234567890").put("templateName", name).put("fresher", scenario.equals("minimal"));
                if (!scenario.equals("minimal")) {
                    profile.put("summary", "Experienced synthetic resume with clear details for verification.");
                    profile.put("skills", "Research, Java, SQL");
                    profile.putArray("qualification").addObject().put("institutionName", "Example Institute")
                            .put("department", "Engineering").put("qualificationEndYear", "2020");
                    var jobs = profile.putArray("experiences");
                    for (int i = 0; i < (scenario.equals("overflow") ? 30 : 1); i++) {
                        jobs.addObject().put("role", "Analyst " + i).put("companyName", "Example Employer")
                                .put("experienceYearStartDate", "2020").put("experienceYearEndDate", "2024")
                                .put("responsibilities", ("Prepared reports and collaborated on assessment. ").repeat(scenario.equals("overflow") ? 12 : 2));
                    }
                }
                String filename = name + "-" + scenario + ".html";
                String html = AccessibleResume.NAME.equals(name) ? AccessibleResume.render(profile)
                        : renderer.generateResumeHtmlContent(json.treeToValue(profile, CandidateDto.class),
                        "fixture", 1L, false).getResumeContent();
                if (html != null) Files.writeString(directory.resolve(filename), html);
                cases.add(Map.of("template", name, "scenario", scenario, "file", filename, "rendered", html != null));
            }
        }
        json.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("manifest.json").toFile(), cases);
        assertTrue(names.size() >= 55);
    }
}
