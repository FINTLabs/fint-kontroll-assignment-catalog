package no.fintlabs.assignment.device;

import no.fintlabs.applicationresourcelocation.ApplicationResourceLocationService;
import no.fintlabs.applicationresourcelocation.NearestResourceLocationDto;
import no.fintlabs.assignment.Assignment;
import no.fintlabs.assignment.AssignmentCreationService;
import no.fintlabs.assignment.AssignmentRepository;
import no.fintlabs.assignment.exception.AssignmentException;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentService;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentService;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.device.group.DeviceGroupAssignment;
import no.fintlabs.device.group.DeviceGroupRepository;
import no.fintlabs.enforcement.LicenseEnforcementService;
import no.fintlabs.exception.ConflictException;
import no.fintlabs.exception.ResourceNotFoundException;
import no.fintlabs.opa.OpaService;
import no.fintlabs.resource.AssignmentResource;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceRepository;
import no.fintlabs.resource.ResourceAssignmentValidator;
import no.fintlabs.user.User;
import no.fintlabs.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeviceAssignmentServiceTest {

    @Mock private DeviceGroupRepository deviceGroupRepository;
    @Mock private UserRepository userRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private ResourceRepository resourceRepository;
    @Mock private ResourceAssignmentValidator resourceAssignmentValidator;
    @Mock private LicenseEnforcementService licenseEnforcementService;
    @Mock private FlattenedDeviceAssignmentService flattenedDeviceAssignmentService;
    @Mock private ApplicationResourceLocationService applicationResourceLocationService;
    @Mock private OpaService opaService;

    private DeviceAssignmentService deviceAssignmentService;

    @BeforeEach
    void setUp() {
        AssignmentCreationService creationService = new AssignmentCreationService(
                assignmentRepository, mock(FlattenedAssignmentService.class),
                flattenedDeviceAssignmentService);
        deviceAssignmentService = new DeviceAssignmentService(deviceGroupRepository, userRepository, assignmentRepository,
                resourceRepository, resourceAssignmentValidator, flattenedDeviceAssignmentService,
                applicationResourceLocationService, opaService, licenseEnforcementService, creationService);
    }

    @Captor
    private ArgumentCaptor<Assignment> assignmentCaptor;

    private DeviceGroup group(long id) {
        return DeviceGroup.builder().id(id).build();
    }

    private Resource resource(long id, String name, UUID azureGroupId) {
        Resource r = new Resource();
        r.setResourceId(String.valueOf(id));
        r.setResourceName(name);
        r.setIdentityProviderGroupObjectId(azureGroupId);
        r.setStatus("ACTIVE");
        return r;
    }

    // -------- createNewAssignment --------

    @Test
    void createNewAssignment_shouldThrowNotFound_whenDeviceGroupMissing() {
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L)
        );

        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void createNewAssignment_shouldThrowNotFound_whenResourceMissing() {
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L))
                .thenThrow(new ResourceNotFoundException("Resource not found: 1"));

        assertThrows(ResourceNotFoundException.class, () ->
                deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L)
        );

        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void createNewAssignment_shouldThrowUnprocessable_whenResourceHasNoAzureGroupId() {
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));

        Resource r = resource(1L, "R", null);
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L))
                .thenThrow(new AssignmentException(HttpStatus.UNPROCESSABLE_ENTITY, "Resource 1 does not have entra group id set"));

        AssignmentException ex = assertThrows(AssignmentException.class, () ->
                deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L)
        );

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void createNewAssignment_shouldThrowUnprocessable_whenResourceIsInactive() {
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));

        Resource r = resource(1L, "R", UUID.randomUUID());
        r.setStatus("INACTIVE");
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L))
                .thenThrow(new AssignmentException(HttpStatus.UNPROCESSABLE_ENTITY, "Resource 1 is not active"));

        AssignmentException ex = assertThrows(AssignmentException.class, () ->
                deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L)
        );

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertEquals("Resource 1 is not active", ex.getMessage());
        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void createNewAssignment_shouldThrowConflict_whenDuplicateAssignmentExists() {
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));

        Resource r = resource(1L, "R", UUID.randomUUID());
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L)).thenReturn(r);

        when(assignmentRepository.findAssignmentsByDeviceGroupRefAndResourceRefAndAssignmentRemovedDateIsNull(100L, 1L))
                .thenReturn(Optional.of(new Assignment()));

        assertThrows(ConflictException.class, () ->
                deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L)
        );

        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void createNewAssignment_shouldThrowConflict_whenCapacityValidationFails() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));

        UUID azureGroupId = UUID.randomUUID();
        Resource r = resource(1L, "Resource A", azureGroupId);
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L)).thenReturn(r);

        when(applicationResourceLocationService.getNearestApplicationResourceLocationForOrgUnit(eq(1L), eq("ou-1")))
                .thenReturn(Optional.empty());

        when(licenseEnforcementService.validateAssignmentCapacity(any(Assignment.class)))
                .thenReturn(false);

        assertThrows(ConflictException.class, () ->
                deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L)
        );

        verify(licenseEnforcementService).validateAssignmentCapacity(any(Assignment.class));
        verify(assignmentRepository, never()).saveAndFlush(any());
    }

    @Test
    void createNewAssignment_shouldSaveAssignment_andSetNearestLocation_whenPresent() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));

        UUID azureGroupId = UUID.randomUUID();
        Resource r = resource(1L, "Resource A", azureGroupId);
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L)).thenReturn(r);

        NearestResourceLocationDto nearest = mock(NearestResourceLocationDto.class);
        when(nearest.orgUnitId()).thenReturn("nearest-ou");
        when(nearest.orgUnitName()).thenReturn("Nearest OU Name");

        when(applicationResourceLocationService.getNearestApplicationResourceLocationForOrgUnit(eq(1L), eq("ou-1")))
                .thenReturn(Optional.of(nearest));

        when(licenseEnforcementService.validateAssignmentCapacity(any(Assignment.class)))
                .thenReturn(true);

        when(assignmentRepository.saveAndFlush(any(Assignment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Assignment saved = deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L);

        assertNotNull(saved);
        InOrder creationOrder = inOrder(resourceAssignmentValidator, assignmentRepository);
        creationOrder.verify(resourceAssignmentValidator).getLockedActiveResourceOrThrow(1L);
        creationOrder.verify(assignmentRepository)
                .findAssignmentsByDeviceGroupRefAndResourceRefAndAssignmentRemovedDateIsNull(100L, 1L);
        assertEquals("dev-user", saved.getAssignerUserName());
        assertEquals(1L, saved.getResourceRef());
        assertEquals("Resource A", saved.getResourceName());
        assertEquals("ou-1", saved.getOrganizationUnitId());
        assertEquals(azureGroupId, saved.getEntraGroupId());
        assertEquals(100L, saved.getDeviceGroupRef());
        assertEquals("nearest-ou", saved.getApplicationResourceLocationOrgUnitId());
        assertEquals("Nearest OU Name", saved.getApplicationResourceLocationOrgUnitName());

        verify(licenseEnforcementService).validateAssignmentCapacity(any(Assignment.class));
        verify(assignmentRepository).saveAndFlush(any(Assignment.class));
        verify(flattenedDeviceAssignmentService).createAndPublishFlattenedAssignmentsSync(saved);
    }

    @Test
    void createNewAssignment_shouldSaveAssignment_withoutNearestLocation_whenEmptyOptional() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");
        when(deviceGroupRepository.findById(100L)).thenReturn(Optional.of(group(100L)));

        UUID azureGroupId = UUID.randomUUID();
        Resource r = resource(1L, "Resource A", azureGroupId);
        when(resourceAssignmentValidator.getLockedActiveResourceOrThrow(1L)).thenReturn(r);

        when(applicationResourceLocationService.getNearestApplicationResourceLocationForOrgUnit(eq(1L), eq("ou-1")))
                .thenReturn(Optional.empty());

        when(licenseEnforcementService.validateAssignmentCapacity(any(Assignment.class)))
                .thenReturn(true);

        when(assignmentRepository.saveAndFlush(any(Assignment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Assignment saved = deviceAssignmentService.createNewAssignment(1L, "ou-1", 100L);

        assertNotNull(saved);
        assertNull(saved.getApplicationResourceLocationOrgUnitId());
        assertNull(saved.getApplicationResourceLocationOrgUnitName());

        verify(licenseEnforcementService).validateAssignmentCapacity(any(Assignment.class));
        verify(assignmentRepository).saveAndFlush(any(Assignment.class));
    }

    // -------- read methods --------

    @Test
    void getAllActiveAssignments_shouldDelegateToRepository() {
        List<Assignment> expected = List.of(new Assignment(), new Assignment());
        when(assignmentRepository.findAllByDeviceGroupRefIsNotNullAndAssignmentRemovedDateIsNull()).thenReturn(expected);

        List<Assignment> result = deviceAssignmentService.getAllActiveAssignments();

        assertSame(expected, result);
        verify(assignmentRepository).findAllByDeviceGroupRefIsNotNullAndAssignmentRemovedDateIsNull();
    }

    @Test
    void getActiveAssignmentsByResource_shouldDelegateToRepository() {
        List<Assignment> expected = List.of(new Assignment());
        when(assignmentRepository.findActiveDeviceAssignmentsByResourceRef(1L)).thenReturn(expected);

        List<Assignment> result = deviceAssignmentService.getActiveAssignmentsByResource(1L);

        assertSame(expected, result);
        verify(assignmentRepository).findActiveDeviceAssignmentsByResourceRef(1L);
    }

    @Test
    void findDeviceGroupAssignmentsForResource_shouldReturnMappedDeviceGroupAssignments() {
        Assignment assignment = new Assignment();
        assignment.setId(10L);
        assignment.setResourceRef(1L);
        assignment.setDeviceGroupRef(100L);
        assignment.setOrganizationUnitId("ou-1");
        assignment.setApplicationResourceLocationOrgUnitName("School A");
        assignment.setAssignerUserName("assigner");
        assignment.setAssignmentDate(new Date());

        DeviceGroup deviceGroup = DeviceGroup.builder()
                .id(100L)
                .sourceId(200L)
                .name("Device group")
                .orgUnitId("ou-1")
                .platform("IOS")
                .deviceType("MOBILE")
                .noOfMembers(3L)
                .build();

        User assigner = User.builder()
                .userName("assigner")
                .firstName("Assigner")
                .lastName("Name")
                .build();

        PageRequest pageRequest = PageRequest.of(0, 20);

        when(deviceGroupRepository.findAssignedToResource(1L, "device", pageRequest))
                .thenReturn(new PageImpl<>(List.of(deviceGroup), pageRequest, 1));
        when(assignmentRepository.findByResourceRefAndDeviceGroupRefInAndAssignmentRemovedDateIsNull(1L, List.of(100L)))
                .thenReturn(List.of(assignment));
        when(userRepository.findByUserNameIn(List.of("assigner"))).thenReturn(List.of(assigner));

        Page<DeviceGroupAssignment> result = deviceAssignmentService.findDeviceGroupAssignmentsForResource(1L, "device", pageRequest);

        assertEquals(1, result.getTotalElements());

        DeviceGroupAssignment mapped = result.getContent().getFirst();
        assertEquals(100L, mapped.getId());
        assertEquals(200L, mapped.getSourceId());
        assertEquals("Device group", mapped.getName());
        assertEquals("ou-1", mapped.getOrgUnitId());
        assertEquals("IOS", mapped.getPlatform());
        assertEquals("MOBILE", mapped.getDeviceType());
        assertEquals(3L, mapped.getNoOfMembers());
        assertEquals(10L, mapped.getAssignmentRef());
        assertEquals("ou-1", mapped.getOrganizationUnitId());
        assertEquals("School A", mapped.getOrganisationUnitName());
        assertEquals("assigner", mapped.getAssignerUsername());
        assertEquals("Assigner Name", mapped.getAssignerDisplayname());
        assertEquals(assignment.getAssignmentDate(), mapped.getAssignmentDate());

        verify(deviceGroupRepository).findAssignedToResource(1L, "device", pageRequest);
        verify(assignmentRepository).findByResourceRefAndDeviceGroupRefInAndAssignmentRemovedDateIsNull(1L, List.of(100L));
    }

    @Test
    void findResourcesAssignedToDeviceGroup_shouldReturnCompactResourceAssignments() {
        Assignment assignment = new Assignment();
        assignment.setId(10L);
        assignment.setResourceRef(1L);
        assignment.setDeviceGroupRef(100L);
        assignment.setAssignerUserName("assigner");

        Resource resource = new Resource();
        resource.setId(1L);
        resource.setResourceId("resource-id");
        resource.setResourceName("Resource");
        resource.setResourceType("License");

        User assigner = User.builder()
                .firstName("Assigner")
                .lastName("Name")
                .build();

        PageRequest pageRequest = PageRequest.of(0, 20);

        when(resourceRepository.findAll(ArgumentMatchers.<Specification<Resource>>any(), eq(pageRequest)))
                .thenReturn(new PageImpl<>(List.of(resource), pageRequest, 1));
        when(assignmentRepository.findAssignmentsByDeviceGroupRefAndResourceRefAndAssignmentRemovedDateIsNull(100L, 1L))
                .thenReturn(Optional.of(assignment));
        when(userRepository.getUserByUserName("assigner")).thenReturn(Optional.of(assigner));

        Page<AssignmentResource> result = deviceAssignmentService.findResourcesAssignedToDeviceGroup(
                100L,
                "ALLTYPES",
                null,
                null,
                pageRequest
        );

        assertEquals(1, result.getTotalElements());

        AssignmentResource mapped = result.getContent().getFirst();
        assertEquals(1L, mapped.getId());
        assertEquals("resource-id", mapped.getResourceId());
        assertEquals("Resource", mapped.getResourceName());
        assertEquals("License", mapped.getResourceType());
        assertEquals(10L, mapped.getAssignmentRef());
        assertEquals("assigner", mapped.getAssignerUsername());
        assertEquals("Assigner Name", mapped.getAssignerDisplayname());

        verify(resourceRepository).findAll(ArgumentMatchers.<Specification<Resource>>any(), eq(pageRequest));
        verify(assignmentRepository).findAssignmentsByDeviceGroupRefAndResourceRefAndAssignmentRemovedDateIsNull(100L, 1L);
    }

    @Test
    void getActiveAssignmentsByDeviceGroup_shouldDelegateToRepository() {
        List<Assignment> expected = List.of(new Assignment());
        when(assignmentRepository.findAssignmentsByDeviceGroupRefAndAssignmentRemovedDateIsNull(100L)).thenReturn(expected);

        List<Assignment> result = deviceAssignmentService.getActiveAssignmentsByDeviceGroup(100L);

        assertSame(expected, result);
        verify(assignmentRepository).findAssignmentsByDeviceGroupRefAndAssignmentRemovedDateIsNull(100L);
    }

    @Test
    void getAssignmentById_shouldDelegateToRepository() {
        Assignment assignment = new Assignment();
        when(assignmentRepository.findById(10L)).thenReturn(Optional.of(assignment));

        Optional<Assignment> result = deviceAssignmentService.getAssignmentById(10L);

        assertTrue(result.isPresent());
        assertSame(assignment, result.get());
        verify(assignmentRepository).findById(10L);
    }

    // -------- deleteAssignment --------

    @Test
    void deleteAssignment_shouldThrowNotFound_whenAssignmentMissing() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");
        when(assignmentRepository.findById(10L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> deviceAssignmentService.deleteAssignment(10L));

        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(flattenedDeviceAssignmentService);
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void deleteAssignment_shouldSetRemovedDate_andAssignerRemoveRef_whenUserFound_andDeleteFlattenedAssignments_andDecreaseLicenses() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");

        Assignment assignment = new Assignment();
        assignment.setId(10L);
        assignment.setDeviceGroupRef(100L);
        assertNull(assignment.getAssignmentRemovedDate());

        when(assignmentRepository.findById(10L)).thenReturn(Optional.of(assignment));

        User user = User.builder().id(123L).build();
        when(userRepository.getUserByUserName("dev-user")).thenReturn(Optional.of(user));

        when(assignmentRepository.saveAndFlush(any(Assignment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        deviceAssignmentService.deleteAssignment(10L);

        verify(assignmentRepository).saveAndFlush(assignmentCaptor.capture());
        Assignment saved = assignmentCaptor.getValue();

        assertNotNull(saved.getAssignmentRemovedDate());
        assertEquals(123L, saved.getAssignerRemoveRef());

        verifyNoInteractions(licenseEnforcementService);

        verify(flattenedDeviceAssignmentService)
                .deleteFlattenedDeviceAssignments(eq(saved), eq("Associated assignment terminated by user"));
    }

    @Test
    void deleteAssignment_shouldStillDeleteFlattenedAssignments_whenAuthenticatedUsernameEmpty_andDecreaseLicenses() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("");

        Assignment assignment = new Assignment();
        assignment.setId(10L);
        assignment.setDeviceGroupRef(100L);

        when(assignmentRepository.findById(10L)).thenReturn(Optional.of(assignment));
        when(assignmentRepository.saveAndFlush(any(Assignment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        deviceAssignmentService.deleteAssignment(10L);

        verify(userRepository, never()).getUserByUserName(anyString());

        verifyNoInteractions(licenseEnforcementService);

        verify(flattenedDeviceAssignmentService)
                .deleteFlattenedDeviceAssignments(eq(assignment), eq("Associated assignment terminated by user"));
    }

    @Test
    void deleteAssignment_shouldNotSetAssignerRemoveRef_whenUserNotFound() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");

        Assignment assignment = new Assignment();
        assignment.setId(10L);
        assignment.setDeviceGroupRef(100L);

        when(assignmentRepository.findById(10L)).thenReturn(Optional.of(assignment));
        when(userRepository.getUserByUserName("dev-user")).thenReturn(Optional.empty());
        when(assignmentRepository.saveAndFlush(any(Assignment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        deviceAssignmentService.deleteAssignment(10L);

        verify(assignmentRepository).saveAndFlush(assignmentCaptor.capture());
        Assignment saved = assignmentCaptor.getValue();

        assertNotNull(saved.getAssignmentRemovedDate());
        assertNull(saved.getAssignerRemoveRef());

        verifyNoInteractions(licenseEnforcementService);
        verify(flattenedDeviceAssignmentService)
                .deleteFlattenedDeviceAssignments(eq(saved), eq("Associated assignment terminated by user"));
    }

    @Test
    void deleteAssignment_shouldThrowNotFound_whenAssignmentIsNotDeviceAssignment() {
        when(opaService.getUserNameAuthenticatedUser()).thenReturn("dev-user");

        Assignment assignment = new Assignment();
        assignment.setId(10L);

        when(assignmentRepository.findById(10L)).thenReturn(Optional.of(assignment));

        assertThrows(ResourceNotFoundException.class, () -> deviceAssignmentService.deleteAssignment(10L));

        verify(assignmentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(flattenedDeviceAssignmentService);
        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void deactivateAssignmentsByResourceId_shouldDeactivateActiveDeviceAssignmentsForResource() {
        Assignment assignment = new Assignment();
        assignment.setId(10L);
        assignment.setDeviceGroupRef(100L);

        when(assignmentRepository.findActiveDeviceAssignmentsByResourceRef(1L)).thenReturn(List.of(assignment));

        deviceAssignmentService.deactivateAssignmentsByResourceId(1L);

        assertNotNull(assignment.getAssignmentRemovedDate());
        verify(assignmentRepository).saveAndFlush(assignment);
        verifyNoInteractions(licenseEnforcementService);
        verify(flattenedDeviceAssignmentService)
                .deleteFlattenedDeviceAssignments(assignment, "Resource is no longer active");
    }
}
