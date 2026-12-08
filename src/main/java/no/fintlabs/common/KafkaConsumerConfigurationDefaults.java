package no.fintlabs.common;

import lombok.extern.slf4j.Slf4j;
import no.novari.kafka.consuming.ErrorHandlerConfiguration;
import no.novari.kafka.consuming.ErrorHandlerFactory;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.FixedBackOff;

import java.util.LinkedHashMap;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@Slf4j
public class KafkaConsumerConfigurationDefaults {

    private final ErrorHandlerFactory errorHandlerFactory;

    public KafkaConsumerConfigurationDefaults(ErrorHandlerFactory errorHandlerFactory) {
        this.errorHandlerFactory = errorHandlerFactory;
    }

    public <T> CommonErrorHandler defaultErrorHandler() {
        return errorHandlerFactory.createErrorHandler(
                ErrorHandlerConfiguration.<T>stepBuilder()
                        .noRetries()
                        .skipFailedRecords()
                        .build()
        );
    }

    public CommonErrorHandler batchErrorHandler() {
        // The recoverer retains the existing skip behavior without Spring Kafka's full offset list.
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                (record, exception) -> { }, new FixedBackOff(0L, 0L));
        errorHandler.setRetryListeners(new RetryListener() {
            @Override
            public void failedDelivery(ConsumerRecord<?, ?> record, Exception exception, int deliveryAttempt) {
                // No retries are configured; log only when recovery has completed.
            }

            @Override
            public void recovered(ConsumerRecord<?, ?> record, Exception exception) {
                log.error("Kafka record skipped by error handler (no retries): topic={}, partition={}, "
                                + "offset={}, cause={}",
                        record.topic(), record.partition(), record.offset(), causeSummary(exception), exception);
            }

            @Override
            public void recovered(ConsumerRecords<?, ?> records, Exception exception) {
                log.error("Kafka batch skipped by error handler (no retries): records={}, offsets={}, cause={}",
                        records.count(), offsetSummary(records), causeSummary(exception), exception);
            }
        });
        return errorHandler;
    }

    private static String offsetSummary(ConsumerRecords<?, ?> records) {
        Map<TopicPartition, LongSummaryStatistics> offsets = new LinkedHashMap<>();
        records.forEach(record -> offsets
                .computeIfAbsent(new TopicPartition(record.topic(), record.partition()),
                        ignored -> new LongSummaryStatistics())
                .accept(record.offset()));
        return offsets.entrySet().stream()
                .map(entry -> "%s-%d[first=%d,last=%d,count=%d]".formatted(
                        entry.getKey().topic(), entry.getKey().partition(),
                        entry.getValue().getMin(), entry.getValue().getMax(), entry.getValue().getCount()))
                .collect(Collectors.joining(", "));
    }

    private static String causeSummary(Exception exception) {
        Throwable cause = exception;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getClass().getSimpleName()
                + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
    }
}
