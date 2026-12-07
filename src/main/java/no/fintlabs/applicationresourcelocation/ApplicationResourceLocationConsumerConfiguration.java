package no.fintlabs.applicationresourcelocation;

import lombok.extern.slf4j.Slf4j;
import no.fintlabs.common.KafkaConsumerConfigurationDefaults;
import no.fintlabs.enforcement.ResourceCountRefreshScheduler;
import no.fintlabs.kafka.KafkaTopics;
import no.novari.kafka.consuming.ParameterizedListenerContainerFactoryService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;

import java.util.Optional;

@Slf4j
@Configuration
public class ApplicationResourceLocationConsumerConfiguration {

    @Bean
    public ConcurrentMessageListenerContainer<String, ApplicationResourceLocation> applicationResourceLocationConsumer(
            ParameterizedListenerContainerFactoryService entityConsumerFactoryService,
            ApplicationResourceLocationRepository applicationResourceLocationRepository,
            ApplicationResourceLocationService applicationResourceLocationService,
            KafkaConsumerConfigurationDefaults kafkaConsumerConfigurationDefaults,
            ResourceCountRefreshScheduler resourceCountRefreshScheduler) {
        return entityConsumerFactoryService.createRecordListenerContainerFactory(
                        ApplicationResourceLocation.class,
                        (ConsumerRecord<String, ApplicationResourceLocation> consumerRecord) -> {

                            String key = consumerRecord.key();
                            ApplicationResourceLocation incoming = consumerRecord.value();

                            if (incoming == null) {
                                log.info("Received tombstone for key: {}", key);
                                applicationResourceLocationService.deleteById(Long.parseLong(key));
                                log.info("Deleted ApplicationResourceLocation with id: {}", key);
                                return;
                            }

                            log.info("Processing ApplicationResourceLocation with id: {} - for applicationResource: {}",
                                    incoming.getId(), incoming.getResourceId());

                            Optional<ApplicationResourceLocation> existingOpt =
                                    applicationResourceLocationRepository.findById(incoming.getId());

                            if (existingOpt.isPresent()) {
                                if (!existingOpt.get().equals(incoming)) {
                                    incoming.setNumberOfResourcesAssigned(existingOpt.get().getNumberOfResourcesAssigned());
                                    applicationResourceLocationRepository.save(incoming);
                                    resourceCountRefreshScheduler.markDirty(existingOpt.get().getApplicationResourceId());
                                    resourceCountRefreshScheduler.markDirty(incoming.getApplicationResourceId());
                                    log.info("Updated ApplicationResourceLocation {}", incoming.getId());
                                } else {
                                    log.info("ApplicationResourceLocation {} unchanged. Skipping update", incoming.getId());
                                }
                            } else {
                                if (incoming.getNumberOfResourcesAssigned() == null) {
                                    incoming.setNumberOfResourcesAssigned(0L);
                                }
                                applicationResourceLocationRepository.save(incoming);
                                resourceCountRefreshScheduler.markDirty(incoming.getApplicationResourceId());
                                log.info("Created ApplicationResourceLocation {}", incoming.getId());
                            }
                        },
                        KafkaTopics.defaultListenerConfiguration(),
                        kafkaConsumerConfigurationDefaults.defaultErrorHandler())
                .createContainer(KafkaTopics.topicNameParameters("applicationresourcelocation-extended"));
    }



}
