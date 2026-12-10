package no.fintlabs.assignment;

import no.fintlabs.applicationresourcelocation.ApplicationResourceLocationService;
import no.fintlabs.assignment.device.DeviceAssignmentService;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentService;
import no.fintlabs.assignment.user.entra.UserEntraMembershipPublisher;
import no.fintlabs.assignment.user.entra.UserEntraMembershipRepository;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentMapper;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentMembershipService;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentRepository;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentService;
import no.fintlabs.enforcement.LicenseEnforcementService;
import no.fintlabs.enforcement.ResourceCountRefreshScheduler;
import no.fintlabs.entra.membership.event.UserResourceGroupMembershipCommand;
import no.fintlabs.exception.ConflictException;
import no.fintlabs.opa.OpaService;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceAssignmentValidator;
import no.fintlabs.resource.ResourceRepository;
import no.fintlabs.user.User;
import no.fintlabs.user.UserRepository;
import no.novari.kafka.producing.ParameterizedTemplate;
import no.novari.kafka.producing.ParameterizedTemplateFactory;
import no.novari.kafka.topic.EventTopicService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static no.fintlabs.assignment.BulkAssignmentRequest.AssigneeType.USER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Import({BulkAssignmentService.class, AssignmentCreationService.class, ResourceAssignmentValidator.class, AssignmentService.class,
        FlattenedAssignmentService.class, UserEntraMembershipPublisher.class, BulkAssignmentServiceTransactionTest.KafkaTestConfig.class})
class BulkAssignmentServiceTransactionTest {
    @Autowired BulkAssignmentService bulkAssignmentService;
    @Autowired AssignmentRepository assignmentRepository;
    @Autowired FlattenedAssignmentRepository flattenedAssignmentRepository;
    @Autowired UserEntraMembershipRepository userEntraMembershipRepository;
    @Autowired ResourceRepository resourceRepository;
    @Autowired UserRepository userRepository;
    @Autowired ParameterizedTemplate<UserResourceGroupMembershipCommand> membershipTemplate;
    @MockBean DeviceAssignmentService deviceAssignmentService;
    @MockBean FlattenedDeviceAssignmentService flattenedDeviceAssignmentService;
    @MockBean FlattenedAssignmentMembershipService flattenedAssignmentMembershipService;
    @MockBean FlattenedAssignmentMapper flattenedAssignmentMapper;
    @MockBean LicenseEnforcementService licenseEnforcementService;
    @MockBean ResourceCountRefreshScheduler resourceCountRefreshScheduler;
    @MockBean ApplicationResourceLocationService locationService;
    @MockBean OpaService opaService;
    @MockBean EventTopicService eventTopicService;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void laterConflictRollsBackRealAssignmentProjectionAndPublication() {
        UUID groupId = UUID.randomUUID();
        resourceRepository.saveAndFlush(Resource.builder().id(10L).status("ACTIVE")
                .licenseEnforcement("FREEALL").identityProviderGroupObjectId(groupId).build());
        userRepository.saveAndFlush(User.builder().id(1L).status("ACTIVE")
                .identityProviderUserObjectId(UUID.randomUUID()).build());
        userRepository.saveAndFlush(User.builder().id(2L).status("ACTIVE")
                .identityProviderUserObjectId(UUID.randomUUID()).build());
        assignmentRepository.saveAndFlush(Assignment.builder().resourceRef(10L).userRef(2L)
                .entraGroupId(groupId).organizationUnitId("org").build());
        when(locationService.getNearestApplicationResourceLocationForOrgUnit(10L, "org")).thenReturn(Optional.empty());

        assertThrows(ConflictException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L, 2L))));

        assertEquals(1, assignmentRepository.count());
        assertEquals(0, flattenedAssignmentRepository.count());
        assertEquals(0, userEntraMembershipRepository.count());
        verify(membershipTemplate, never()).send(org.mockito.ArgumentMatchers.any());
        verify(licenseEnforcementService, never()).recalculateAssignedResourcesForResource(anyLong());
    }

    @TestConfiguration
    static class KafkaTestConfig {
        @Bean
        ParameterizedTemplate<UserResourceGroupMembershipCommand> membershipTemplate() {
            return mock(ParameterizedTemplate.class);
        }

        @Bean
        ParameterizedTemplateFactory parameterizedTemplateFactory(
                ParameterizedTemplate<UserResourceGroupMembershipCommand> membershipTemplate) {
            ParameterizedTemplateFactory factory = mock(ParameterizedTemplateFactory.class);
            when(factory.createTemplate(UserResourceGroupMembershipCommand.class)).thenReturn(membershipTemplate);
            return factory;
        }
    }
}
