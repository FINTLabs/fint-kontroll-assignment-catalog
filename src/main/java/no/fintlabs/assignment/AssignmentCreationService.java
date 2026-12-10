package no.fintlabs.assignment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import no.fintlabs.applicationresourcelocation.NearestResourceLocationDto;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentService;
import no.fintlabs.assignment.exception.AssignmentException;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentService;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.exception.ConflictException;
import no.fintlabs.resource.Resource;
import no.fintlabs.role.Role;
import no.fintlabs.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@Slf4j
@RequiredArgsConstructor
public class AssignmentCreationService {
    private final AssignmentRepository assignmentRepository;
    private final FlattenedAssignmentService flattenedAssignmentService;
    private final FlattenedDeviceAssignmentService flattenedDeviceAssignmentService;

    public void assertNoExistingUserAssignment(Long resourceRef, Long userRef) {
        if (assignmentRepository.findAssignmentByUserRefAndResourceRefAndAssignmentRemovedDateIsNull(userRef, resourceRef).isPresent()) {
            log.warn("Active assignment already exists for user {} and resource {}", userRef, resourceRef);
            throw new ConflictException("Active assignment already exists for user " + userRef + " and resource " + resourceRef);
        }
    }

    public void assertNoExistingRoleAssignment(Long resourceRef, Long roleRef) {
        if (assignmentRepository.findAssignmentByRoleRefAndResourceRefAndAssignmentRemovedDateIsNull(roleRef, resourceRef).isPresent()) {
            log.warn("Active assignment already exists for role {} and resource {}", roleRef, resourceRef);
            throw new ConflictException("Active assignment already exists for role " + roleRef + " and resource " + resourceRef);
        }
    }

    public void assertNoExistingDeviceGroupAssignment(Long resourceRef, Long deviceGroupRef) {
        if (assignmentRepository.findAssignmentsByDeviceGroupRefAndResourceRefAndAssignmentRemovedDateIsNull(deviceGroupRef, resourceRef).isPresent()) {
            throw new ConflictException("Active assignment already exists for resource " + resourceRef + " and device group " + deviceGroupRef);
        }
    }

    public void validateUser(User user) {
        Long userRef = user.getId();
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw new AssignmentException(HttpStatus.UNPROCESSABLE_ENTITY, "User " + userRef + " is not active");
        }
        if (user.getIdentityProviderUserObjectId() == null) {
            throw new AssignmentException(HttpStatus.UNPROCESSABLE_ENTITY, "User " + userRef + " does not have entra user id set");
        }
    }

    public void validateRole(Role role) {
        if (!"ACTIVE".equalsIgnoreCase(role.getRoleStatus())) {
            throw new AssignmentException(HttpStatus.UNPROCESSABLE_ENTITY, "Role " + role.getId() + " is not active");
        }
    }

    public Assignment prepareUser(Long resourceRef, Resource resource, String organizationUnitId, User user,
                                  Optional<NearestResourceLocationDto> location, String assignerUsername) {
        Assignment assignment = AssignmentFactory.newAssignment(resourceRef, organizationUnitId, assignerUsername, user.getId(), null);
        AssignmentFactory.populateUser(assignment, user);
        AssignmentFactory.enrichByResource(assignment, resource, location);
        return assignment;
    }

    public Assignment prepareRole(Long resourceRef, Resource resource, String organizationUnitId, Role role,
                                  Optional<NearestResourceLocationDto> location, String assignerUsername) {
        Assignment assignment = AssignmentFactory.newAssignment(resourceRef, organizationUnitId, assignerUsername, null, role.getId());
        AssignmentFactory.populateRole(assignment, role);
        AssignmentFactory.enrichByResource(assignment, resource, location);
        return assignment;
    }

    public Assignment prepareDeviceGroup(Long resourceRef, Resource resource, String organizationUnitId, DeviceGroup deviceGroup,
                                         Optional<NearestResourceLocationDto> location, String assignerUsername) {
        return AssignmentFactory.newDeviceAssignment(resourceRef, resource, organizationUnitId,
                deviceGroup, location, assignerUsername);
    }

    public Assignment saveAndProject(Assignment assignment) {
        return saveAndProject(assignment, true);
    }

    public Assignment saveAndProjectWithoutUsageRecalculation(Assignment assignment) {
        return saveAndProject(assignment, false);
    }

    private Assignment saveAndProject(Assignment assignment, boolean recalculateUsage) {
        Assignment saved = assignmentRepository.saveAndFlush(assignment);
        log.info("Saved assignment {}", saved);
        if (assignment.getDeviceGroupRef() != null) {
            if (recalculateUsage) {
                flattenedDeviceAssignmentService.createAndPublishFlattenedAssignmentsSync(saved);
            } else {
                flattenedDeviceAssignmentService.createAndPublishFlattenedAssignmentsSync(saved, false);
            }
        } else if (recalculateUsage) {
            flattenedAssignmentService.createForNewAssignment(saved);
        } else {
            flattenedAssignmentService.createForNewAssignment(saved, false);
        }
        return saved;
    }
}
