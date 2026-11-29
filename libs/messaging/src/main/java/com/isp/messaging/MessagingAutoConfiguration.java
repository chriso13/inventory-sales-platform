package com.isp.messaging;

import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

/** Registered automatically (AutoConfiguration.imports): services only add the dependency. */
@AutoConfiguration(after = {JdbcTemplateAutoConfiguration.class, KafkaAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class})
@ConditionalOnClass({KafkaTemplate.class, JdbcTemplate.class})
@EnableScheduling
public class MessagingAutoConfiguration {

    @Bean
    OutboxService outboxService(JdbcTemplate jdbc) {
        return new OutboxService(jdbc);
    }

    @Bean
    com.isp.messaging.audit.AuditClient auditClient(OutboxService outbox, PlatformTransactionManager tm,
                                                    @Value("${spring.application.name:unknown}") String service) {
        return new com.isp.messaging.audit.AuditClient(outbox, tm, service);
    }

    /** Records every refused request as a DENIED security line (the same user on the same endpoint at most once a minute). */
    @Bean
    @ConditionalOnProperty(name = "messaging.outbox.enabled", havingValue = "true", matchIfMissing = true)
    com.isp.common.web.AccessDeniedListener accessDeniedAudit(com.isp.messaging.audit.AuditClient audit) {
        return new com.isp.messaging.audit.AccessDeniedAudit(audit);
    }

    @Bean
    InboxService inboxService(JdbcTemplate jdbc) {
        return new InboxService(jdbc);
    }

    @Bean
    @ConditionalOnProperty(name = "messaging.outbox.enabled", havingValue = "true", matchIfMissing = true)
    OutboxPublisher outboxPublisher(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka,
                                    PlatformTransactionManager tm,
                                    @Value("${messaging.outbox.batch-size:50}") int batchSize) {
        return new OutboxPublisher(jdbc, kafka, tm, batchSize);
    }

    /** Retries with exponential backoff (1s, 2s, 4s, 8s), then parks the record on "<topic>.DLT". */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", 0));
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(4);
        backOff.setInitialInterval(1000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(10000);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(MalformedEventException.class);
        return handler;
    }
}
