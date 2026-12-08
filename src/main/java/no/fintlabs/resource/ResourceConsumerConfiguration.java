package no.fintlabs.resource;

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
import java.util.Objects;

@Slf4j
@Configuration
public class ResourceConsumerConfiguration {
    private final ResourceRepository resourceRepository;
    private final ResourceService resourceService;
    private final KafkaConsumerConfigurationDefaults kafkaConsumerConfigurationDefaults;
    private final ResourceCountRefreshScheduler resourceCountRefreshScheduler;

    public ResourceConsumerConfiguration(ResourceRepository resourceRepository,
                                         ResourceService resourceService,
                                         KafkaConsumerConfigurationDefaults kafkaConsumerConfigurationDefaults,
                                         ResourceCountRefreshScheduler resourceCountRefreshScheduler) {
        this.resourceRepository = resourceRepository;
        this.resourceService = resourceService;
        this.kafkaConsumerConfigurationDefaults = kafkaConsumerConfigurationDefaults;
        this.resourceCountRefreshScheduler = resourceCountRefreshScheduler;
    }

    @Bean
    public ConcurrentMessageListenerContainer<String, Resource> resourceConsumer(
            ParameterizedListenerContainerFactoryService entityConsumerFactoryService
    ) {

        return entityConsumerFactoryService.createRecordListenerContainerFactory(
                        Resource.class,
                        this::processResource,
                        KafkaTopics.defaultListenerConfiguration(),
                        kafkaConsumerConfigurationDefaults.defaultErrorHandler())
                .createContainer(KafkaTopics.topicNameParameters("resource-group"));
    }

    void processResource(ConsumerRecord<String, Resource> record) {
        Resource incomingResource = record.value();
        log.info("Processing resource: {}", incomingResource.getId());
        if(incomingResource.getIdentityProviderGroupObjectId() == null) {
            log.warn("Resource {} has no identity provider group object id. Skipping.", incomingResource.getId());
            return;
        }

        Optional<Resource> existingResourceOptional = resourceRepository.findById(incomingResource.getId());

        if (existingResourceOptional.isPresent()) {
            Resource existingResource = existingResourceOptional.get();
            if (!existingResource.equals(incomingResource)) {
                resourceService.saveUpdatedResource(incomingResource);
                if (!Objects.equals(existingResource.getIdentityProviderGroupObjectId(),
                        incomingResource.getIdentityProviderGroupObjectId())) {
                    resourceCountRefreshScheduler.markDirty(incomingResource.getId());
                }
            } else {
                log.info("Resource {} already exists and is equal to the incoming resource. Skipping.", incomingResource.getId());
            }
        } else {
            resourceService.save(incomingResource);
            resourceCountRefreshScheduler.markDirty(incomingResource.getId());
        }
    }
}
