package com.make_profile.service.impl.resume;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.make_profile.configuration.RabbitMQConfig;
import com.make_profile.dto.candidates.CandidateDto;
import com.make_profile.dto.master.GeneratePdfDto;
import com.make_profile.dto.master.ResponcePdfDto;
import com.make_profile.dto.resume.GeneratePdfResponseDto;
import com.make_profile.exception.MakeProfileException;
import com.make_profile.service.resume.CreateResumeTemplateService;
import com.make_profile.service.resume.GeneratePdfService;

import com.make_profile.utility.CommonConstants;
import io.micrometer.common.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.UUID;

@Service
public class GeneratePdfServiceImpl implements GeneratePdfService {

    private static final Logger logger = LoggerFactory.getLogger(GeneratePdfServiceImpl.class);


    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private LegacyPdfAccess legacyJobs;

    @Autowired
    CreateResumeTemplateService createResumeTemplateService;

    @Override
    public GeneratePdfResponseDto generatingJobIdForPdf(CandidateDto candidate, String username, Long userId, boolean additionalDetails, String oldJobId) throws MakeProfileException {
        return generatingPdfJobId(candidate, username, userId, additionalDetails, oldJobId);
    }


    @Override
    public GeneratePdfResponseDto generatingPdfJobId(CandidateDto candidate, String username, Long userId, boolean additionalDetails, String oldJobId) throws MakeProfileException {
        logger.debug("Service :: generatingPdfJobId :: Entered");
        String pdfobId = null;
        String jobIdToString = null;

        GeneratePdfResponseDto jobIdResponse = new GeneratePdfResponseDto();
        try {


            GeneratePdfResponseDto candidateDetails = createResumeTemplateService.generateResumeHtmlContent(candidate, username, userId, additionalDetails);

            if(Objects.nonNull(candidateDetails) && Objects.nonNull(candidateDetails.getResumeContent()) && !candidateDetails.getResumeContent().isEmpty()){

            pdfobId = UUID.randomUUID().toString();
            GeneratePdfDto job = new GeneratePdfDto();
            job.setJobId(pdfobId);
            job.setHtmlContent(candidateDetails.getResumeContent());

            ObjectMapper objectMapper = new ObjectMapper();
            jobIdToString = objectMapper.writeValueAsString(job);

            legacyJobs.register(pdfobId, userId, candidate.getTemplateName());
            rabbitTemplate.convertAndSend("pdf_request_queue", jobIdToString);

            jobIdResponse.setJobId(pdfobId);
            jobIdResponse.setName(candidateDetails.getName());

            }

            jobIdToString = null;

        } catch (MakeProfileException e) {
            logger.error("Service :: generatingPdfJobId :: MakeProfileException :: " + e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Service :: generatingPdfJobId :: Exception :: " + e.getMessage());
        }
        logger.debug("Service :: generatingPdfJobId :: Exited");
        return jobIdResponse;
    }

    @Override
    public ResponcePdfDto downloadAsBytes(String jobId) {
        logger.debug("Service :: downloadAsBytes :: Entered");

        ResponcePdfDto responcePdf = new ResponcePdfDto();
        try {
            Path file = legacyJobs.preview(jobId);

            responcePdf.setResumePdf(new byte[0]);
            if (Files.exists(file)) {
                byte[] pdfBytes = Files.readAllBytes(file);
                responcePdf.setResumePdf(pdfBytes);
            }

        } catch (Exception e) {
            if (e instanceof org.springframework.web.server.ResponseStatusException status) throw status;
            logger.warn("Could not read legacy PDF");
        }
        logger.debug("Service :: downloadAsBytes :: Exited");
        return responcePdf;
    }

}
