package com.make_profile.service.impl.resume;

import com.make_profile.configuration.RabbitMQConfig;
import com.make_profile.dto.master.ResponcePdfDto;
import com.make_profile.dto.master.ResumeTemplateDto;
import com.make_profile.entity.master.CreditsEntity;
import com.make_profile.exception.MakeProfileException;
import com.make_profile.repository.master.CreditsRepository;
import com.make_profile.service.master.CreditsService;
import com.make_profile.service.resume.GeneratePdfListernerResponseService;
import com.make_profile.utility.CommonConstants;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;


import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;


@Service
public class GeneratePdfListenerServiceImpl implements GeneratePdfListernerResponseService {

    private static final Logger logger = LoggerFactory.getLogger(GeneratePdfListenerServiceImpl.class);


    public static final Map<String, byte[]> generatedPdfs = new ConcurrentHashMap<>();

    @Autowired
    CreditsService creditsService;

    @Autowired
    CreditsRepository creditsRepository;
    @Autowired
    LegacyPdfAccess legacyJobs;


    @Override
    public ResponcePdfDto generatePdfBytesByRabbitMQ(String jobId) {
        ResponcePdfDto result = new ResponcePdfDto();
        result.setResumePdf(legacyJobs.previewBytes(jobId));
        return result;
    }


    @Override
    public ResponcePdfDto generateResumeUsingByte(String jobId, String templateName, Long userId) throws MakeProfileException {
        ResponcePdfDto result = new ResponcePdfDto();
        result.setResumePdf(legacyJobs.purchase(jobId));
        return result;
    }


    @RabbitListener(queues = "pdf_response_queues", ackMode = "MANUAL", autoStartup = "${MAKEPROFILES_LEGACY_PDF_LISTENER_ENABLED:true}")
    public void receivePdfResponse(Message message, Channel channel) {

        logger.debug("Service :: receivePdfResponse :: Entered");
        try {
            System.out.println("rabbit mq lister correctly");
            String jobId = message.getMessageProperties().getHeader("jobId");
            if (Objects.isNull(jobId)) {
                logger.error("Service :: receivePdfResponse :: jobId is NULL");
                channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
                return;
            }
//            byte[] pdfBytes = message.getBody();
//            if (Objects.isNull(pdfBytes)) {
//                logger.error("Service :: receivePdfResponse :: Empty PDF for jobId={}", jobId);
//                channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
//                return;
//            }
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);

            logger.debug("Service :: receivePdfResponse :: Success for jobId={}", jobId);

        } catch (Exception e) {
            logger.error("Service :: receivePdfResponse :: Exception", e);
            try {
                channel.basicNack(message.getMessageProperties().getDeliveryTag(), false, false);
            } catch (Exception ex) {
                logger.error("Service :: receivePdfResponse :: NACK failed", ex);
            }
        }
        logger.debug("Service :: receivePdfResponse :: Exited");
    }


}
