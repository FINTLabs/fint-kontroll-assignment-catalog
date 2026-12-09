package no.fintlabs.device.groupmembership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import no.fintlabs.device.Device;
import no.fintlabs.device.DeviceRepository;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentService;
import no.fintlabs.device.group.DeviceGroupRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
class DeviceGroupMembershipService {

    private final DeviceGroupMembershipRepository deviceGroupMembershipRepository;
    private final DeviceGroupRepository deviceGroupRepository;
    private final DeviceRepository deviceRepository;
    private final FlattenedDeviceAssignmentService flattenedDeviceAssignmentService;

    private DeviceGroupMembership mapFromIncoming(DeviceGroupMembership incoming) {
        return DeviceGroupMembership.builder()
                .deviceGroupId(incoming.getDeviceGroupId())
                .deviceId(incoming.getDeviceId())
                .membershipStatus(incoming.getMembershipStatus())
                .membershipStatusChanged(incoming.getMembershipStatusChanged())
                .build();
    }

    private DeviceGroupMembership mapExistingFromIncoming(DeviceGroupMembership existing, DeviceGroupMembership incoming) {
        return existing.toBuilder()
                .membershipStatus(incoming.getMembershipStatus())
                .membershipStatusChanged(incoming.getMembershipStatusChanged())
                .build();
    }

    public void saveOrUpdate(DeviceGroupMembership incoming) {
        validateIncomingMembership(incoming);
        deviceGroupMembershipRepository.findById(new DeviceGroupMembershipId(incoming.getDeviceId(), incoming.getDeviceGroupId())).ifPresentOrElse(existing ->
                updateDeviceGroupMembership(existing, incoming), () -> createNewDeviceGroupMembership(incoming));
    }

    private void validateIncomingMembership(DeviceGroupMembership incoming) {
        Device device = deviceRepository.findById(incoming.getDeviceId())
                .orElseThrow(() -> new IllegalArgumentException("Device not found: " + incoming.getDeviceId()));
        if (!deviceGroupRepository.existsById(incoming.getDeviceGroupId())) {
            throw new IllegalArgumentException("Device group not found: " + incoming.getDeviceGroupId());
        }
        if (incoming.isActive() && device.getDataObjectId() == null) {
            log.error("Active device group membership rejected: device {} has no data object id", incoming.getDeviceId());
            throw new IllegalArgumentException("Active device group membership requires a data object id: " + incoming.getDeviceId());
        }
    }

    private void updateDeviceGroupMembership(
            DeviceGroupMembership existing,
            DeviceGroupMembership incoming
    ) {
        String existingMembershipStatus = existing.getMembershipStatus();
        DeviceGroupMembership updated =
                deviceGroupMembershipRepository.save(mapExistingFromIncoming(existing, incoming));

        log.info("Updated device group membership {}", existing.getDeviceId());

        transition(existingMembershipStatus, incoming.getMembershipStatus(), updated);
    }

    private void transition(String from, String to, DeviceGroupMembership updated) {
        boolean wasActive = isActive(from);
        boolean isActive = isActive(to);

        if (wasActive && !isActive) {
            flattenedDeviceAssignmentService.deactivateAssignmentsForMembership(
                    updated.getDeviceId(),
                    updated.getDeviceGroupId()
            );
        } else if (!wasActive && isActive) {
            flattenedDeviceAssignmentService.addAssignmentsForMembership(updated);
        }
    }

    private boolean isActive(String membershipStatus) {
        return "ACTIVE".equalsIgnoreCase(membershipStatus);
    }

    private void createNewDeviceGroupMembership(DeviceGroupMembership incoming) {
        DeviceGroupMembership newDeviceGroupMembership = mapFromIncoming(incoming);
        DeviceGroupMembership saved = deviceGroupMembershipRepository.save(newDeviceGroupMembership);
        log.info("Saved new device group membership {}", newDeviceGroupMembership.getDeviceId());
        if (saved.isActive()) {
            flattenedDeviceAssignmentService.addAssignmentsForMembership(saved);
        }

    }

}
