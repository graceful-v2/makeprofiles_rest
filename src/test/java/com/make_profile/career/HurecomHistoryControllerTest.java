package com.make_profile.career;

import com.make_profile.dto.master.AppliedJobDto;
import com.make_profile.repository.candidates.CandidatesRepository;
import com.make_profile.service.master.AppliedJobService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class HurecomHistoryControllerTest {
    @Test
    void usesTheSignedInOwnersCandidateAndReturnsOnlyHistoryFields() {
        var candidates = mock(CandidatesRepository.class);
        var jobs = mock(AppliedJobService.class);
        var row = new AppliedJobDto();
        row.setJobId("SYNTHETIC-1");
        row.setLocation("Pune");
        row.setStatus("Applied");
        row.setTenant("private-fixture-tenant");
        when(candidates.getCandidateIdByUserName("fixture")).thenReturn(7L);
        when(jobs.getAppliedJobs(7L)).thenReturn(List.of(row));
        var controller = new HurecomHistoryController(candidates, jobs);
        assertEquals(List.of(new HurecomHistoryController.HistoricalApplication("SYNTHETIC-1", "Pune", "Applied")),
                controller.applications(() -> "fixture"));
        assertEquals(List.of(), controller.applications(() -> "another-fixture"));
        verify(jobs).getAppliedJobs(7L);
        verifyNoMoreInteractions(jobs);
    }
}
