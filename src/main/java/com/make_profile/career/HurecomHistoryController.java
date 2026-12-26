package com.make_profile.career;

import com.make_profile.repository.candidates.CandidatesRepository;
import com.make_profile.service.master.AppliedJobService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/career/hurecom")
public class HurecomHistoryController {
    private final CandidatesRepository candidates;
    private final AppliedJobService applications;

    public HurecomHistoryController(CandidatesRepository candidates, AppliedJobService applications) {
        this.candidates = candidates;
        this.applications = applications;
    }

    @GetMapping("/applications")
    public List<HistoricalApplication> applications(Principal principal) {
        Long candidate = candidates.getCandidateIdByUserName(principal.getName());
        if (candidate == null || candidate <= 0) return List.of();
        return applications.getAppliedJobs(candidate).stream().limit(200)
                .map(row -> new HistoricalApplication(row.getJobId(), row.getLocation(), row.getStatus()))
                .toList();
    }

    public record HistoricalApplication(String reference, String location, String recordedStatus) {}
}
