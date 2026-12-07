package no.fintlabs.resource;

import no.fintlabs.common.KafkaConsumerConfigurationDefaults;
import no.fintlabs.enforcement.ResourceCountRefreshScheduler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ResourceConsumerConfigurationTest {

    private static final UUID RESOURCE_ENTRA_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");

    private final ResourceRepository resourceRepository = mock(ResourceRepository.class);
    private final ResourceService resourceService = mock(ResourceService.class);
    private final KafkaConsumerConfigurationDefaults kafkaConsumerConfigurationDefaults = mock(KafkaConsumerConfigurationDefaults.class);
    private final ResourceCountRefreshScheduler resourceCountRefreshScheduler = mock(ResourceCountRefreshScheduler.class);
    private final ResourceConsumerConfiguration resourceConsumerConfiguration =
            new ResourceConsumerConfiguration(resourceRepository, resourceService, kafkaConsumerConfigurationDefaults,
                    resourceCountRefreshScheduler);

    @Test
    void processResourceShouldSkipIncomingInactiveResourceWhenUnchanged() {
        Resource resource = Resource.builder()
                .id(1L)
                .identityProviderGroupObjectId(RESOURCE_ENTRA_ID)
                .status("INACTIVE")
                .build();
        when(resourceRepository.findById(resource.getId())).thenReturn(Optional.of(resource));

        resourceConsumerConfiguration.processResource(record(resource));

        verify(resourceService, never()).saveUpdatedResource(any(Resource.class));
        verify(resourceService, never()).save(any(Resource.class));
    }

    @Test
    void processResourceShouldSaveUpdatedIncomingResource() {
        Resource existingResource = Resource.builder()
                .id(1L)
                .identityProviderGroupObjectId(RESOURCE_ENTRA_ID)
                .status("ACTIVE")
                .resourceName("Old name")
                .build();
        Resource incomingResource = Resource.builder()
                .id(1L)
                .identityProviderGroupObjectId(RESOURCE_ENTRA_ID)
                .status("INACTIVE")
                .resourceName("New name")
                .build();
        when(resourceRepository.findById(incomingResource.getId())).thenReturn(Optional.of(existingResource));

        resourceConsumerConfiguration.processResource(record(incomingResource));

        verify(resourceService).saveUpdatedResource(incomingResource);
    }

    @Test
    void processResourceShouldSkipIncomingActiveResourceWhenUnchanged() {
        Resource resource = Resource.builder()
                .id(1L)
                .identityProviderGroupObjectId(RESOURCE_ENTRA_ID)
                .status("ACTIVE")
                .build();
        when(resourceRepository.findById(resource.getId())).thenReturn(Optional.of(resource));

        resourceConsumerConfiguration.processResource(record(resource));

        verify(resourceService, never()).save(resource);
    }

    @Test
    void changingResourceEntraGroupSchedulesCountRefresh() {
        Resource previous = Resource.builder().id(1L).identityProviderGroupObjectId(RESOURCE_ENTRA_ID).build();
        Resource incoming = Resource.builder().id(1L).identityProviderGroupObjectId(UUID.randomUUID()).build();
        when(resourceRepository.findById(1L)).thenReturn(Optional.of(previous));

        resourceConsumerConfiguration.processResource(record(incoming));

        verify(resourceCountRefreshScheduler).markDirty(1L);
    }

    @Test
    void newResourceSchedulesCountRefresh() {
        Resource incoming = Resource.builder().id(1L).identityProviderGroupObjectId(RESOURCE_ENTRA_ID).build();

        resourceConsumerConfiguration.processResource(record(incoming));

        verify(resourceCountRefreshScheduler).markDirty(1L);
    }

    private ConsumerRecord<String, Resource> record(Resource resource) {
        return new ConsumerRecord<>("resource-group", 0, 0, resource.getId().toString(), resource);
    }
}
