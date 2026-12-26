package com.make_profile.controller.candidates;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.make_profile.dto.candidates.CandidateAdditionalDetailsDto;
import com.make_profile.dto.candidates.CandidateDto;
import com.make_profile.dto.candidates.CandidateImageDto;
import com.make_profile.service.candidates.CandidateService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.websocket.server.PathParam;

@RestController
@RequestMapping("/candidate")
public class CandidatesController {

    private static final Logger logger = LoggerFactory.getLogger(CandidatesController.class);

    @Autowired
    CandidateService candidateService;

    @Autowired
    HttpServletRequest httpRequest;

    private void requireOwnedCandidate(Long candidateId) {
        var principal = httpRequest.getUserPrincipal();
        CandidateDto owned = principal == null ? null : candidateService.getCandidateById(principal.getName());
        if (candidateId == null || owned == null || !candidateId.equals(owned.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @PostMapping("/create")
    public ResponseEntity<?> createCandidate(@RequestBody CandidateDto candidateDto,
                                             @RequestHeader("username") String username, @RequestHeader("userid") Long userid) {
        logger.debug("Controller :: createCandidate :: Entered");

        if (userid != null) {
            candidateDto.setCreatedUser(Long.valueOf(userid));
        }

        CandidateDto createCandidateDto = candidateService.createCandidate(candidateDto, username);

        logger.debug("Controller :: createCandidate :: Exited");

        return new ResponseEntity<>(createCandidateDto, HttpStatus.OK);
    }

    @GetMapping
    public ResponseEntity<?> getCandidateById() {
        logger.debug("Controller :: getCandidateById :: Entered");

        String userName = httpRequest.getUserPrincipal() == null ? null : httpRequest.getUserPrincipal().getName();
        CandidateDto candidateById = null;

        if (userName != null) {
            candidateById = candidateService.getCandidateById(userName);
        }
        userName = null;
        logger.debug("Controller :: getCandidateById :: Exited");

        return new ResponseEntity<>(candidateById, HttpStatus.OK);
    }

    @GetMapping("/{id:[0-9]+}")
    public ResponseEntity<?> byOwnedId(@org.springframework.web.bind.annotation.PathVariable Long id) {
        requireOwnedCandidate(id);
        return getCandidateById();
    }

    @PostMapping("/upload-image")
    public ResponseEntity<?> uploadCandidateImage(@ModelAttribute CandidateImageDto candidateImageDto) {
        logger.debug("Controller :: uploadCandidateImage :: Entered");

        requireOwnedCandidate(candidateImageDto.getCandidateId());
        byte[] uploadCandidateImagId = candidateService.uploadCandidateImage(candidateImageDto);

        logger.debug("Controller :: uploadCandidateImage :: Exited");

        return new ResponseEntity<>(uploadCandidateImagId, HttpStatus.OK);
    }

    @PostMapping("/get-image")
    public ResponseEntity<?> getCandidateImage(@RequestParam("candidateId") Long candidateId) {
        logger.debug("Controller :: getCandidateImage :: Entered");

        requireOwnedCandidate(candidateId);
        byte[] uploadCandidateImagId = candidateService.getCandidateImage(candidateId);

        logger.debug("Controller :: getCandidateImage :: Exited");

        return new ResponseEntity<>(uploadCandidateImagId, HttpStatus.OK);
    }

    @PostMapping("/save-additoinal-details")
    public ResponseEntity<?> saveAdditionalDetails(
            @RequestBody CandidateAdditionalDetailsDto candidateAdditionalDetailsDto,
            @RequestHeader("username") String username) {
        logger.debug("Controller :: saveAdditionalDetails :: Entered");

        requireOwnedCandidate(candidateAdditionalDetailsDto.getCandidateId());
        var owner = candidateService.getCandidateById(httpRequest.getUserPrincipal().getName());
        if (!java.util.Objects.equals(owner.getMobileNumber(), candidateAdditionalDetailsDto.getMobileNumber())) {
            return ResponseEntity.badRequest().build();
        }
        boolean createCandidateDto = candidateService.saveAdditionalDetails(candidateAdditionalDetailsDto);

        logger.debug("Controller :: saveAdditionalDetails :: Exited");

        return new ResponseEntity<>(createCandidateDto, HttpStatus.OK);
    }

    @GetMapping("/by_mobile")
    public ResponseEntity<?> getAdditionalDetails(@RequestParam("mobile") String mobile) {
        logger.debug("Controller :: getAdditionalDetails :: Entered");

        var principal = httpRequest.getUserPrincipal();
        CandidateDto owned = principal == null ? null : candidateService.getCandidateById(principal.getName());
        if (owned == null || !mobile.strip().equals(owned.getMobileNumber())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        CandidateAdditionalDetailsDto candidateDetails = candidateService.getCandidateDetails(mobile.strip());

        logger.debug("Controller :: getAdditionalDetails :: Exited");

        return new ResponseEntity<>(candidateDetails, HttpStatus.OK);
    }

    @PostMapping("/check_mobile")
    public ResponseEntity<?> checkMobileExists(@RequestParam("mobile") String mobile) {
        logger.debug("Controller :: checkMobileExists :: Entered");

        boolean exists = candidateService.mobileExists(mobile);

        logger.debug("Controller :: checkMobileExists :: Exited");
        return new ResponseEntity<>(exists, HttpStatus.OK);
    }

    @PostMapping("/check_candidate")
    public ResponseEntity<?> checkCandidateExitsDetailsWihtNewDetails(@RequestBody CandidateDto candidateDto,
                                                                      @RequestHeader("username") String username, @RequestHeader("userid") Long userid) {
        logger.debug("Controller :: checkCandidateExitsDetailsWihtNewDetails :: Entered");

        requireOwnedCandidate(candidateDto.getId());
        boolean status = candidateService.checkCandidateExistDetails(candidateDto, username);

        logger.debug("Controller :: checkCandidateExitsDetailsWihtNewDetails :: Exited");

        return new ResponseEntity<>(status, HttpStatus.OK);
    }


    @PostMapping("/get-bytearray")
    public ResponseEntity<?> getCandidateResumeByteArray(@RequestBody CandidateDto candidateDto,@RequestParam("additionalDetails") boolean additionalDetails
    ) {
        logger.debug("Controller :: getCandidateResumeByteArray :: Entered");

        if (candidateDto.getId() != null) requireOwnedCandidate(candidateDto.getId());
        byte[] status = candidateService.candidateResumeByteArray(candidateDto,additionalDetails);

        logger.debug("Controller :: getCandidateResumeByteArray :: Exited");

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=resume.pdf")
                .contentType(MediaType.APPLICATION_PDF)
                .body(status);
    }

    @GetMapping("/delete-image")
    public ResponseEntity<?> removeCandidateImage(@RequestParam("candidateId") String candidateId) {
        logger.debug("Controller :: removeCandidateImage :: Entered");

        requireOwnedCandidate(Long.valueOf(candidateId));
        candidateService.removeCandidateImage(Long.valueOf(candidateId));

        logger.debug("Controller :: removeCandidateImage :: Exited");

        return new ResponseEntity<>(HttpStatus.OK);
    }

}
