package com.banking.frauddetectionservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class RecoveryConfig {
    @Bean
    DefaultErrorHandler fraudRecovery(KafkaTemplate<String, Object> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template);
        recoverer.setFailIfSendResultIsError(true);
        // Park failures for reconciliation instead of approving on incomplete data.
        return new DefaultErrorHandler(recoverer, new FixedBackOff(0, 0));
    }
}
