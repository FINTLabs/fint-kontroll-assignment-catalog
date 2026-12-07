package no.fintlabs.assignment;

import lombok.RequiredArgsConstructor;
import no.fintlabs.applicationresourcelocation.ApplicationResourceLocationService;
import no.fintlabs.applicationresourcelocation.NearestResourceLocationDto;
import no.fintlabs.assignment.exception.AssignmentException;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.device.group.DeviceGroupRepository;
import no.fintlabs.exception.ResourceNotFoundException;
import no.fintlabs.enforcement.LicenseEnforcementService;
import no.fintlabs.opa.OpaService;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceAssignmentValidator;
import no.fintlabs.resource.ResourceRepository;
import no.fintlabs.role.Role;
import no.fintlabs.role.RoleRepository;
import no.fintlabs.user.User;
import no.fintlabs.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BulkAssignmentService {
    private final ResourceRepository resourceRepository;
    private final ResourceAssignmentValidator resourceAssignmentValidator;
    private final AssignmentCreationService assignmentCreationService;
    private final LicenseEnforcementService licenseEnforcementService;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final DeviceGroupRepository deviceGroupRepository;
    private final ApplicationResourceLocationService applicationResourceLocationService;
    private final OpaService opaService;

    @Transactional
    public List<SimpleAssignment> createAssignments(BulkAssignmentRequest request) {
        List<Resource> resources = resourceRepository.findAllById(request.resourceRefs());
        Set<Long> foundResourceRefs = resources.stream()
                .map(Resource::getId)
                .collect(Collectors.toSet());

        List<Long> missingResourceRefs = request.resourceRefs().stream()
                .filter(resourceRef -> !foundResourceRefs.contains(resourceRef))
                .toList();
        if (!missingResourceRefs.isEmpty()) {
            throw new ResourceNotFoundException("Resources not found: " + missingResourceRefs);
        }

        // Lock every resource in the same order before projections start taking usage locks.
        Map<Long, Resource> resourcesById = new HashMap<>();
        for (Long resourceRef : request.resourceRefs().stream().sorted().toList()) {
            resourcesById.put(resourceRef, resourceAssignmentValidator.getLockedActiveResourceOrThrow(resourceRef));
        }
        List<Long> hardstopResourceRefs = request.resourceRefs().stream()
                .filter(resourceRef -> licenseEnforcementService.isHardStopEnforced(resourcesById.get(resourceRef)))
                .toList();
        if (!hardstopResourceRefs.isEmpty()) {
            throw new AssignmentException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "HARDSTOP resources cannot be bulk assigned: " + hardstopResourceRefs);
        }
        Map<Long, User> usersById = request.assigneeType() == BulkAssignmentRequest.AssigneeType.USER
                ? loadUsers(request.assigneeRefs()) : Map.of();
        Map<Long, Role> rolesById = request.assigneeType() == BulkAssignmentRequest.AssigneeType.ROLE
                ? loadRoles(request.assigneeRefs()) : Map.of();
        Map<Long, DeviceGroup> deviceGroupsById = request.assigneeType() == BulkAssignmentRequest.AssigneeType.DEVICE_GROUP
                ? loadDeviceGroups(request.assigneeRefs()) : Map.of();

        Map<Long, Optional<NearestResourceLocationDto>> nearestLocations = request.resourceRefs().stream()
                .collect(Collectors.toMap(Function.identity(), resourceRef ->
                        applicationResourceLocationService.getNearestApplicationResourceLocationForOrgUnit(
                                resourceRef, request.organizationUnitId())));
        String assignerUsername = opaService.getUserNameAuthenticatedUser();

        List<SimpleAssignment> created = new ArrayList<>();
        for (Long resourceRef : request.resourceRefs()) {
            Resource resource = resourcesById.get(resourceRef);
            Optional<NearestResourceLocationDto> nearestLocation = nearestLocations.get(resourceRef);
            for (Long assigneeRef : request.assigneeRefs()) {
                Assignment assignment = switch (request.assigneeType()) {
                    case USER -> {
                        assignmentCreationService.assertNoExistingUserAssignment(resourceRef, assigneeRef);
                        yield assignmentCreationService.prepareUser(resourceRef, resource, request.organizationUnitId(), usersById.get(assigneeRef),
                                nearestLocation, assignerUsername);
                    }
                    case ROLE -> {
                        assignmentCreationService.assertNoExistingRoleAssignment(resourceRef, assigneeRef);
                        yield assignmentCreationService.prepareRole(resourceRef, resource, request.organizationUnitId(), rolesById.get(assigneeRef),
                                nearestLocation, assignerUsername);
                    }
                    case DEVICE_GROUP -> {
                        assignmentCreationService.assertNoExistingDeviceGroupAssignment(resourceRef, assigneeRef);
                        yield assignmentCreationService.prepareDeviceGroup(resourceRef, resource, request.organizationUnitId(), deviceGroupsById.get(assigneeRef),
                                nearestLocation, assignerUsername);
                    }
                };
                created.add(assignmentCreationService.saveAndProjectWithoutUsageRecalculation(assignment).toSimpleAssignment());
            }
        }
        request.resourceRefs().stream().sorted()
                .forEach(licenseEnforcementService::recalculateAssignedResourcesForResource);
        return created;
    }

    private Map<Long, User> loadUsers(List<Long> refs) {
        Map<Long, User> users = indexById(userRepository.findAllById(refs), User::getId);
        refs.stream().filter(ref -> !users.containsKey(ref)).findFirst()
                .ifPresent(ref -> { throw new ResourceNotFoundException("User not found: " + ref); });
        users.values().forEach(assignmentCreationService::validateUser);
        return users;
    }

    private Map<Long, Role> loadRoles(List<Long> refs) {
        Map<Long, Role> roles = indexById(roleRepository.findAllById(refs), Role::getId);
        refs.stream().filter(ref -> !roles.containsKey(ref)).findFirst()
                .ifPresent(ref -> { throw new ResourceNotFoundException("Role not found: " + ref); });
        roles.values().forEach(assignmentCreationService::validateRole);
        return roles;
    }

    private Map<Long, DeviceGroup> loadDeviceGroups(List<Long> refs) {
        Map<Long, DeviceGroup> deviceGroups = indexById(deviceGroupRepository.findAllById(refs), DeviceGroup::getId);
        refs.stream().filter(ref -> !deviceGroups.containsKey(ref)).findFirst()
                .ifPresent(ref -> { throw new ResourceNotFoundException("Device group not found: " + ref); });
        return deviceGroups;
    }

    private <T> Map<Long, T> indexById(List<T> targets, Function<T, Long> id) {
        return targets.stream().collect(Collectors.toMap(id, Function.identity()));
    }
}
