package no.fintlabs.enforcement;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import no.fintlabs.applicationresourcelocation.ApplicationResourceLocation;
import no.fintlabs.applicationresourcelocation.ApplicationResourceLocationRepository;
import no.fintlabs.assignment.Assignment;
import no.fintlabs.assignment.AssignmentRepository;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentRepository;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentRepository;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.entra.membership.MembershipStatus;
import no.fintlabs.kodeverk.Handhevingstype;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceAvailabilityPublishingComponent;
import no.fintlabs.resource.ResourceRepository;
import no.fintlabs.role.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional
public class LicenseEnforcementService {

    private final ResourceRepository resourceRepository;
    private final ApplicationResourceLocationRepository applicationResourceLocationRepository;
    private final ResourceAvailabilityPublishingComponent resourceAvailabilityPublishingComponent;
    private final AssignmentRepository assignmentRepository;
    private final FlattenedAssignmentRepository flattenedAssignmentRepository;
    private final FlattenedDeviceAssignmentRepository flattenedDeviceAssignmentRepository;
    private final ResourceCountRefreshScheduler resourceCountRefreshScheduler;

    @Value("${fint.kontroll.assignment-catalog.license-enforcement.hardstop-enable:true}")
    private boolean hardstopEnabled;

    public void updateAssignedResourcesOnDeviceGroupUpdate(DeviceGroup deviceGroup) {
        List<Assignment> assignments = getAssignmentsByDeviceGroup(deviceGroup.getId());
        if (assignments.isEmpty()) {
            log.info("No assignment found for device group {} with id : {}", deviceGroup.getName(), deviceGroup.getId());
        }
        recalculateAssignedResourcesInOrder(assignments);
    }

    private boolean isHardStop(Resource resource) {
        return hardstopEnabled && Objects.equals(resource.getLicenseEnforcement(), Handhevingstype.HARDSTOP.name());
    }

    private List<Assignment> getAssignmentsByRole(Long roleId) {
        return assignmentRepository.findAssignmentsByRoleRefAndAssignmentRemovedDateIsNull(roleId);
    }

    private List<Assignment> getAssignmentsByDeviceGroup(Long deviceGroupId) {
        return assignmentRepository.findAssignmentsByDeviceGroupRefAndAssignmentRemovedDateIsNull(deviceGroupId);
    }

    public boolean recalculateAssignmentsForRole(Role role) {
        List<Assignment> assignments = getAssignmentsByRole(role.getId());
        if (assignments.isEmpty()) {
            log.info("No assignment found for role {} with id : {}", role.getRoleName(), role.getId());
        }
        recalculateAssignedResourcesInOrder(assignments);
        return true;
    }

    private void recalculateAssignedResourcesInOrder(List<Assignment> assignments) {
        assignments.stream()
                .map(Assignment::getResourceRef)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .forEach(resourceCountRefreshScheduler::markDirty);
    }

    public boolean recalculateAssignedResources(Assignment assignment) {
        if (assignment == null) {
            log.warn("Cannot recalculate assigned resources without an assignment");
            return false;
        }

        return recalculateAssignedResourcesForResource(assignment.getResourceRef());
    }

    public boolean recalculateAssignedResourcesForResource(Long resourceId) {
        if (resourceId == null) {
            log.warn("Cannot recalculate assigned resources without resource id");
            return false;
        }

        Resource resource = resourceRepository.lockByResourceId(resourceId);
        List<ApplicationResourceLocation> locations = applicationResourceLocationRepository.lockByApplicationResourceId(resourceId);
        AssignedResourceCounts counts = countAssignedResources(resource, locations);

        if (isHardStop(resource) && exceedsLimits(resource, counts)) {
            log.error("Resource {} exceeds its configured assignment capacity during reconciliation; " +
                            "persisting observed counts and keeping all assignments active. resourceCount={}, resourceLimit={}",
                    resourceId, counts.resourceCount(), resourceLimit(resource));
        }

        persistCounts(resource, counts);
        return true;
    }

    public boolean validateAssignmentCapacity(Assignment assignment) {
        return getAssignmentCapacityFailure(assignment).isEmpty();
    }

    public Optional<String> getAssignmentCapacityFailure(Assignment assignment) {
        Resource resource = resourceRepository.lockByResourceId(assignment.getResourceRef());
        if (!isHardStop(resource)) {
            return Optional.empty();
        }

        String orgUnitId = assignment.getApplicationResourceLocationOrgUnitId();
        List<ApplicationResourceLocation> targets = orgUnitId == null
                ? List.of()
                : applicationResourceLocationRepository.lockByApplicationResourceIdAndOrgUnitId(resource.getId(), orgUnitId);

        // An assignee already counted globally can still be new to the target location.
        long resourceCount = countActiveAssignees(resource) + countNewAssignees(assignment, null);
        long locationDelta = targets.isEmpty() ? 0L : countNewAssignees(assignment, orgUnitId);
        List<ApplicationResourceLocationCount> targetCounts = targets.stream()
                .map(location -> new ApplicationResourceLocationCount(location,
                        countActiveAssigneesForLocation(resource.getId(), orgUnitId) + locationDelta))
                .toList();

        return capacityFailure(resource, new AssignedResourceCounts(resourceCount, targetCounts));
    }

    private AssignedResourceCounts countAssignedResources(Resource resource, List<ApplicationResourceLocation> locations) {
        return new AssignedResourceCounts(
                countActiveAssignees(resource),
                locations.stream()
                        .map(location -> new ApplicationResourceLocationCount(
                                location,
                                countActiveAssigneesForLocation(resource.getId(), location.getOrgUnitId())
                        ))
                        .toList()
        );
    }

    // A null orgUnitId includes all assignments for the resource, even those without a location.
    private long countNewAssignees(Assignment assignment, String orgUnitId) {
        Long resourceRef = assignment.getResourceRef();
        if (assignment.getUserRef() != null) {
            if (assignment.getEntraUserId() == null) {
                return 0L;
            }
            boolean alreadyAssigned = flattenedAssignmentRepository.isUserAssigned(
                    assignment.getEntraUserId(), resourceRef, orgUnitId, MembershipStatus.ACTIVE);
            return alreadyAssigned ? 0L : 1L;
        }
        if (assignment.getRoleRef() != null) {
            return flattenedAssignmentRepository.countNewRoleAssignees(
                    assignment.getRoleRef(), resourceRef, orgUnitId, MembershipStatus.ACTIVE);
        }
        if (assignment.getDeviceGroupRef() != null) {
            return flattenedDeviceAssignmentRepository.countNewDeviceGroupAssignees(
                    assignment.getDeviceGroupRef(), resourceRef, orgUnitId, MembershipStatus.ACTIVE);
        }
        return 0L;
    }

    private boolean exceedsLimits(Resource resource, AssignedResourceCounts counts) {
        return capacityFailure(resource, counts).isPresent();
    }

    private Optional<String> capacityFailure(Resource resource, AssignedResourceCounts counts) {
        if (counts.resourceCount() > resourceLimit(resource)) {
            log.info("Resource limit exceeded for ref {}", resource.getId());
            return Optional.of("Cannot assign resource " + resource.getId() + ": projected resource usage "
                    + counts.resourceCount() + " exceeds license limit " + resourceLimit(resource) + ".");
        }
        for (ApplicationResourceLocationCount locationCount : counts.locationCounts()) {
            Long limit = locationCount.location().getResourceLimit();
            if (limit != null && locationCount.count() > limit) {
                log.info("Application resource limit exceeded for ref {} and orgUnitId {}",
                        resource.getId(), locationCount.location().getOrgUnitId());
                return Optional.of("Cannot assign resource " + resource.getId() + " at location "
                        + locationCount.location().getOrgUnitId() + ": projected location usage "
                        + locationCount.count() + " exceeds license limit " + limit + ".");
            }
        }
        return Optional.empty();
    }

    private void persistCounts(Resource resource, AssignedResourceCounts counts) {
        boolean resourceChanged = !Objects.equals(resource.getNumberOfResourcesAssigned(), counts.resourceCount());
        if (resourceChanged) {
            resource.setNumberOfResourcesAssigned(counts.resourceCount());
            resourceRepository.save(resource);
            log.info("Total assigned resources for resource {} has been updated to {}",
                    resource.getResourceId(), counts.resourceCount());
        }

        counts.locationCounts().forEach(locationCount -> {
            ApplicationResourceLocation location = locationCount.location();
            boolean locationChanged = !Objects.equals(location.getNumberOfResourcesAssigned(), locationCount.count());
            if (locationChanged) {
                location.setNumberOfResourcesAssigned(locationCount.count());
                applicationResourceLocationRepository.save(location);
            }
            resourceAvailabilityPublishingComponent.updateResourceAvailability(location, resource);
        });
    }

    private long resourceLimit(Resource resource) {
        return resource.getResourceLimit() == null ? 0L : resource.getResourceLimit();
    }

    private long countActiveAssignees(Resource resource) {
        return flattenedAssignmentRepository.countDistinctAssigneesByResourceRefAndMembershipStatus(
                resource.getId(), MembershipStatus.ACTIVE)
                + flattenedDeviceAssignmentRepository.countDistinctAssigneesByResourceRefAndMembershipStatus(
                resource.getId(), MembershipStatus.ACTIVE);
    }

    private long countActiveAssigneesForLocation(Long resourceId, String orgUnitId) {
        return flattenedAssignmentRepository.countDistinctAssigneesByResourceRefAndOrgUnitIdAndMembershipStatus(
                resourceId,
                orgUnitId,
                MembershipStatus.ACTIVE)
                + flattenedDeviceAssignmentRepository.countDistinctAssigneesByResourceRefAndOrgUnitIdAndMembershipStatus(
                resourceId,
                orgUnitId,
                MembershipStatus.ACTIVE);
    }

    private record AssignedResourceCounts(long resourceCount, List<ApplicationResourceLocationCount> locationCounts) {
    }

    private record ApplicationResourceLocationCount(ApplicationResourceLocation location, long count) {
    }
}
