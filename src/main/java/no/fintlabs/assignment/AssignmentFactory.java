package no.fintlabs.assignment;

import no.fintlabs.applicationresourcelocation.NearestResourceLocationDto;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.resource.Resource;
import no.fintlabs.role.Role;
import no.fintlabs.user.User;

import java.time.LocalDateTime;
import java.util.Optional;

public final class AssignmentFactory {
    private AssignmentFactory() {
    }

    public static Assignment newAssignment(Long resourceRef, String organizationUnitId, String assignerUsername,
                                           Long userRef, Long roleRef) {
        return Assignment.builder()
                .assignerUserName(assignerUsername)
                .resourceRef(resourceRef)
                .organizationUnitId(organizationUnitId)
                .userRef(userRef)
                .roleRef(roleRef)
                .build();
    }

    public static void populateUser(Assignment assignment, User user) {
        assignment.setEntraUserId(user.getIdentityProviderUserObjectId());
        assignment.setUserFirstName(user.getFirstName());
        assignment.setUserLastName(user.getLastName());
        assignment.setUserUserType(user.getUserType());
    }

    public static void populateRole(Assignment assignment, Role role) {
        assignment.setRoleName(role.getRoleName());
        assignment.setRoleType(role.getRoleType());
    }

    public static void enrichByResource(Assignment assignment, Resource resource,
                                        Optional<NearestResourceLocationDto> nearestLocation) {
        assignment.setResourceName(resource.getResourceName());
        assignment.setAssignmentId(resource.getId() + "_" + assignment.assignmentIdSuffix() + "_" + LocalDateTime.now());
        assignment.setEntraGroupId(resource.getIdentityProviderGroupObjectId());
        setLocation(assignment, nearestLocation);
    }

    public static Assignment newDeviceAssignment(Long resourceRef, Resource resource, String organizationUnitId, DeviceGroup deviceGroup,
                                                 Optional<NearestResourceLocationDto> nearestLocation, String assignerUsername) {
        Assignment assignment = Assignment.builder()
                .assignerUserName(assignerUsername)
                .resourceRef(resourceRef)
                .organizationUnitId(organizationUnitId)
                .resourceName(resource.getResourceName())
                .assignmentId(String.format("%s_deviceGroup_%s_%s", resourceRef, deviceGroup.getId(), LocalDateTime.now()))
                .entraGroupId(resource.getIdentityProviderGroupObjectId())
                .deviceGroupRef(deviceGroup.getId())
                .build();
        setLocation(assignment, nearestLocation);
        return assignment;
    }

    private static void setLocation(Assignment assignment, Optional<NearestResourceLocationDto> nearestLocation) {
        nearestLocation.ifPresent(location -> {
            assignment.setApplicationResourceLocationOrgUnitId(location.orgUnitId());
            assignment.setApplicationResourceLocationOrgUnitName(location.orgUnitName());
        });
    }
}
