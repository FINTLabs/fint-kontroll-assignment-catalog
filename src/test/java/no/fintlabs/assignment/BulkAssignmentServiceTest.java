package no.fintlabs.assignment;

import no.fintlabs.applicationresourcelocation.ApplicationResourceLocationService;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentService;
import no.fintlabs.assignment.exception.AssignmentException;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentService;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.device.group.DeviceGroupRepository;
import no.fintlabs.enforcement.LicenseEnforcementService;
import no.fintlabs.exception.ConflictException;
import no.fintlabs.exception.ResourceNotFoundException;
import no.fintlabs.opa.OpaService;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceAssignmentValidator;
import no.fintlabs.resource.ResourceRepository;
import no.fintlabs.role.Role;
import no.fintlabs.role.RoleRepository;
import no.fintlabs.user.User;
import no.fintlabs.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static no.fintlabs.assignment.BulkAssignmentRequest.AssigneeType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BulkAssignmentServiceTest {
    @Mock ResourceRepository resourceRepository;
    @Mock AssignmentRepository assignmentRepository;
    @Mock FlattenedAssignmentService flattenedAssignmentService;
    @Mock FlattenedDeviceAssignmentService flattenedDeviceAssignmentService;
    @Mock LicenseEnforcementService licenseEnforcementService;
    @Mock UserRepository userRepository;
    @Mock RoleRepository roleRepository;
    @Mock DeviceGroupRepository deviceGroupRepository;
    @Mock ApplicationResourceLocationService locationService;
    @Mock OpaService opaService;
    BulkAssignmentService bulkAssignmentService;

    @BeforeEach
    void setUp() {
        bulkAssignmentService = new BulkAssignmentService(resourceRepository,
                new ResourceAssignmentValidator(resourceRepository),
                new AssignmentCreationService(assignmentRepository, flattenedAssignmentService, flattenedDeviceAssignmentService),
                licenseEnforcementService,
                userRepository, roleRepository, deviceGroupRepository, locationService, opaService);
    }

    @Test
    void createsManyUsersAndRecalculatesResourceOnce() {
        Resource resource = resource(10L, "FREEALL");
        stubResources(List.of(10L), resource);
        when(userRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(user(1L), user(2L)));
        when(locationService.getNearestApplicationResourceLocationForOrgUnit(10L, "org")).thenReturn(Optional.empty());
        assignIdsOnSave();

        List<SimpleAssignment> created = bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L, 2L)));

        assertEquals(List.of(1L, 2L), created.stream().map(SimpleAssignment::getUserRef).toList());
        verify(flattenedAssignmentService, times(2)).createForNewAssignment(any(Assignment.class), eq(false));
        verify(licenseEnforcementService, times(1)).recalculateAssignedResourcesForResource(10L);
        verify(locationService, times(1)).getNearestApplicationResourceLocationForOrgUnit(10L, "org");
    }

    @Test
    void locksResourcesInIdOrderButReturnsRequestOrder() {
        Resource first = resource(10L, "FREEALL");
        Resource second = resource(20L, "FLOATING");
        when(resourceRepository.findAllById(List.of(20L, 10L))).thenReturn(List.of(first, second));
        when(resourceRepository.lockByResourceId(10L)).thenReturn(first);
        when(resourceRepository.lockByResourceId(20L)).thenReturn(second);
        when(roleRepository.findAllById(List.of(7L))).thenReturn(List.of(Role.builder().id(7L).roleStatus("ACTIVE").build()));
        when(locationService.getNearestApplicationResourceLocationForOrgUnit(anyLong(), eq("org"))).thenReturn(Optional.empty());
        assignIdsOnSave();

        List<SimpleAssignment> created = bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(20L, 10L), ROLE, List.of(7L)));

        assertEquals(List.of(20L, 10L), created.stream().map(SimpleAssignment::getResourceRef).toList());
        InOrder locks = inOrder(resourceRepository);
        locks.verify(resourceRepository).lockByResourceId(10L);
        locks.verify(resourceRepository).lockByResourceId(20L);
        InOrder recalculations = inOrder(licenseEnforcementService);
        recalculations.verify(licenseEnforcementService).recalculateAssignedResourcesForResource(10L);
        recalculations.verify(licenseEnforcementService).recalculateAssignedResourcesForResource(20L);
    }

    @Test
    void createsDeviceGroupsWithoutPerPairRecalculation() {
        Resource resource = resource(10L, "FREEALL");
        stubResources(List.of(10L), resource);
        when(deviceGroupRepository.findAllById(List.of(3L, 4L))).thenReturn(List.of(
                DeviceGroup.builder().id(3L).build(), DeviceGroup.builder().id(4L).build()));
        when(locationService.getNearestApplicationResourceLocationForOrgUnit(10L, "org")).thenReturn(Optional.empty());
        assignIdsOnSave();

        bulkAssignmentService.createAssignments(new BulkAssignmentRequest("org", List.of(10L), DEVICE_GROUP, List.of(3L, 4L)));

        verify(flattenedDeviceAssignmentService, times(2)).createAndPublishFlattenedAssignmentsSync(any(Assignment.class), eq(false));
        verify(licenseEnforcementService, times(1)).recalculateAssignedResourcesForResource(10L);
    }

    @Test
    void hardstopPolicyFollowsEnforcementSwitch() {
        Resource resource = resource(10L, "HARDSTOP");
        stubResources(List.of(10L), resource);
        when(licenseEnforcementService.isHardStopEnforced(resource)).thenReturn(true);

        assertThrows(AssignmentException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L))));
        verifyNoInteractions(assignmentRepository);

        reset(licenseEnforcementService);
        when(userRepository.findAllById(List.of(1L))).thenReturn(List.of(user(1L)));
        when(locationService.getNearestApplicationResourceLocationForOrgUnit(10L, "org")).thenReturn(Optional.empty());
        assignIdsOnSave();
        assertEquals(1, bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L))).size());
    }

    @Test
    void rejectsMissingResourcesBeforeWrites() {
        when(resourceRepository.findAllById(List.of(10L, 20L))).thenReturn(List.of(resource(10L, "FREEALL")));
        assertThrows(ResourceNotFoundException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L, 20L), USER, List.of(1L))));
        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void rejectsMissingUserBeforeWrites() {
        Resource resource = resource(10L, "FREEALL");
        stubResources(List.of(10L), resource);
        when(userRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(user(1L)));

        assertThrows(ResourceNotFoundException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L, 2L))));

        verifyNoInteractions(assignmentRepository, flattenedAssignmentService, locationService);
        verify(licenseEnforcementService, never()).recalculateAssignedResourcesForResource(anyLong());
    }

    @Test
    void rejectsInactiveUserBeforeWrites() {
        Resource resource = resource(10L, "FREEALL");
        stubResources(List.of(10L), resource);
        User inactive = user(1L);
        inactive.setStatus("INACTIVE");
        when(userRepository.findAllById(List.of(1L))).thenReturn(List.of(inactive));

        assertThrows(AssignmentException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L))));

        verifyNoInteractions(assignmentRepository, flattenedAssignmentService, locationService);
        verify(licenseEnforcementService, never()).recalculateAssignedResourcesForResource(anyLong());
    }

    @Test
    void rejectsMissingDeviceGroupBeforeWrites() {
        Resource resource = resource(10L, "FREEALL");
        stubResources(List.of(10L), resource);
        when(deviceGroupRepository.findAllById(List.of(3L))).thenReturn(List.of());

        assertThrows(ResourceNotFoundException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), DEVICE_GROUP, List.of(3L))));

        verifyNoInteractions(assignmentRepository, flattenedDeviceAssignmentService, locationService);
        verify(licenseEnforcementService, never()).recalculateAssignedResourcesForResource(anyLong());
    }

    @Test
    void stopsAfterPairConflictWithoutRecalculation() {
        Resource resource = resource(10L, "FREEALL");
        stubResources(List.of(10L), resource);
        when(userRepository.findAllById(List.of(1L, 2L, 3L))).thenReturn(List.of(user(1L), user(2L), user(3L)));
        when(locationService.getNearestApplicationResourceLocationForOrgUnit(10L, "org")).thenReturn(Optional.empty());
        assignIdsOnSave();
        when(assignmentRepository.findAssignmentByUserRefAndResourceRefAndAssignmentRemovedDateIsNull(anyLong(), eq(10L)))
                .thenAnswer(invocation -> invocation.<Long>getArgument(0) == 2L
                        ? Optional.of(new Assignment()) : Optional.empty());

        assertThrows(ConflictException.class, () -> bulkAssignmentService.createAssignments(
                new BulkAssignmentRequest("org", List.of(10L), USER, List.of(1L, 2L, 3L))));
        verify(assignmentRepository, times(1)).saveAndFlush(any());
        verify(licenseEnforcementService, never()).recalculateAssignedResourcesForResource(anyLong());
    }

    private void stubResources(List<Long> refs, Resource resource) {
        when(resourceRepository.findAllById(refs)).thenReturn(List.of(resource));
        when(resourceRepository.lockByResourceId(resource.getId())).thenReturn(resource);
    }

    private void assignIdsOnSave() {
        AtomicLong nextId = new AtomicLong(1);
        when(assignmentRepository.saveAndFlush(any(Assignment.class))).thenAnswer(invocation -> {
            Assignment assignment = invocation.getArgument(0);
            assignment.setId(nextId.getAndIncrement());
            return assignment;
        });
    }

    private static Resource resource(long id, String enforcement) {
        return Resource.builder().id(id).status("ACTIVE").identityProviderGroupObjectId(UUID.randomUUID())
                .licenseEnforcement(enforcement).build();
    }

    private static User user(long id) {
        return User.builder().id(id).status("ACTIVE").identityProviderUserObjectId(UUID.randomUUID()).build();
    }
}
