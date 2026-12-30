package com.make_profile.career;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "makeprofiles.pdf-worker-enabled", havingValue = "true")
public class ResumeJobQueues {
    private final ResumeWorkspace resumes;
    private final ObjectMapper json;

    public ResumeJobQueues(ResumeWorkspace resumes, ObjectMapper json) {
        this.resumes = resumes;
        this.json = json;
    }

    @Bean
    org.springframework.amqp.rabbit.core.RabbitAdmin careerPdfAdmin(
            org.springframework.amqp.rabbit.connection.ConnectionFactory connection) {
        return new org.springframework.amqp.rabbit.core.RabbitAdmin(connection);
    }

    @Bean
    Declarables careerPdfQueues() {
        return new Declarables(queue(ResumeWorkspace.REQUEST_QUEUE), queue(ResumeWorkspace.RESPONSE_QUEUE),
                QueueBuilder.durable(ResumeWorkspace.REQUEST_QUEUE + ".dead").build(),
                QueueBuilder.durable(ResumeWorkspace.RESPONSE_QUEUE + ".dead").build());
    }

    private Queue queue(String name) {
        return QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(name + ".dead").build();
    }

    @RabbitListener(queues = ResumeWorkspace.RESPONSE_QUEUE, ackMode = "MANUAL")
    public void response(Message message, com.rabbitmq.client.Channel channel) throws java.io.IOException {
        long delivery = message.getMessageProperties().getDeliveryTag();
        try {
            var result = json.readTree(message.getBody());
            resumes.recordResult(result.path("jobId").asText(), result.path("state").asText());
        } catch (Exception invalid) {
            org.slf4j.LoggerFactory.getLogger(ResumeJobQueues.class)
                    .warn("Career PDF result rejected ({})", invalid.getClass().getSimpleName());
            channel.basicNack(delivery, false, false);
            return;
        }
        channel.basicAck(delivery, false);
    }
}
