package no.fintlabs.enforcement;

import no.fintlabs.DatabaseIntegrationTest;
import no.fintlabs.applicationresourcelocation.ApplicationResourceLocation;
import no.fintlabs.assignment.Assignment;
import no.fintlabs.assignment.device.entra.DeviceEntraMembership;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignment;
import no.fintlabs.assignment.user.entra.UserEntraMembership;
import no.fintlabs.assignment.user.projection.FlattenedAssignment;
import no.fintlabs.device.Device;
import no.fintlabs.device.group.DeviceGroup;
import no.fintlabs.device.groupmembership.DeviceGroupMembership;
import no.fintlabs.entra.membership.EntraMembershipSyncStatus;
import no.fintlabs.entra.membership.MembershipStatus;
import no.fintlabs.kodeverk.Handhevingstype;
import no.fintlabs.membership.Membership;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceAvailabilityPublishingComponent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "fint.kontroll.assignment-catalog.license-enforcement.hardstop-enable=true")
@Testcontainers
@Import(LicenseEnforcementService.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class AssignmentCapacityIntegrationTest extends DatabaseIntegrationTest {

    @Autowired
    private TestEntityManager em;
    @Autowired
    private LicenseEnforcementService service;
    @MockitoBean
    private ResourceAvailabilityPublishingComponent availabilityPublisher;

    private final UUID groupId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private Resource resource;
    private ApplicationResourceLocation schoolB;

    @BeforeEach
    void setUp() {
        resource = em.persist(Resource.builder()
                .id(1L).resourceId("app").identityProviderGroupObjectId(groupId)
                .resourceLimit(2L).licenseEnforcement(Handhevingstype.HARDSTOP.name()).build());
        em.persist(location(1L, "A"));
        schoolB = em.persist(location(2L, "B"));
    }

    @Test
    void directUserNeedsCapacityOnlyWhereTheyAreNew() {
        assignUser(userId, groupId, "A");
        assignUser(UUID.randomUUID(), groupId, "B");

        assertThat(service.validateAssignmentCapacity(directUser("A"))).isTrue();
        assertThat(service.validateAssignmentCapacity(directUser("B"))).isFalse();
        schoolB.setResourceLimit(2L);
        assertThat(service.validateAssignmentCapacity(directUser("B"))).isTrue();
    }

    @Test
    void nullLocationLimitDoesNotRestrictCapacity() {
        schoolB.setResourceLimit(null);
        assertThat(service.validateAssignmentCapacity(directUser("B"))).isTrue();

        schoolB.setResourceLimit(0L);
        assertThat(service.validateAssignmentCapacity(directUser("B"))).isFalse();

        schoolB.setResourceLimit(null);
        resource.setResourceLimit(0L);
        assertThat(service.validateAssignmentCapacity(directUser("B"))).isFalse();
    }

    @Test
    void overallocatedLocationDoesNotBlockAnotherLocationOrAnUnlocatedAssignment() {
        schoolB.setResourceLimit(0L);
        assignUser(UUID.randomUUID(), groupId, "B");

        assertThat(service.validateAssignmentCapacity(directUser("A"))).isTrue();
        assertThat(service.validateAssignmentCapacity(directUser(null))).isTrue();
        resource.setResourceLimit(1L);
        assertThat(service.validateAssignmentCapacity(directUser(null))).isFalse();
    }

    @Test
    void roleCountsDistinctNewMembersSeparatelyForResourceAndLocation() {
        assignUser(userId, groupId, "A");
        UUID newUser = UUID.randomUUID();
        addRoleMember(1L, userId, "ACTIVE");
        addRoleMember(2L, newUser, "ACTIVE");
        addRoleMember(3L, newUser, "ACTIVE");
        addRoleMember(4L, UUID.randomUUID(), "INACTIVE");
        Assignment role = Assignment.builder().resourceRef(1L).roleRef(10L)
                .applicationResourceLocationOrgUnitId("B").build();

        // One new user globally, two at B.
        assertThat(service.validateAssignmentCapacity(role)).isFalse();
        schoolB.setResourceLimit(2L);
        assertThat(service.validateAssignmentCapacity(role)).isTrue();
        resource.setResourceLimit(1L);
        assertThat(service.validateAssignmentCapacity(role)).isFalse();
    }

    @Test
    void deviceInAnotherGroupCanBeNewToTheTargetLocationAtTheResourceLimit() {
        resource.setResourceLimit(1L);
        schoolB.setResourceLimit(0L);
        Device device = em.persist(Device.builder().id(1L).sourceId("dev").serialNumber("123")
                .dataObjectId(UUID.randomUUID()).status("ACTIVE").platform("Windows").deviceType("PC").build());
        for (long id : new long[]{10L, 20L}) {
            em.persist(DeviceGroup.builder().id(id).sourceId(id).name("group-" + id)
                    .platform("Windows").deviceType("PC").build());
            em.persist(DeviceGroupMembership.builder().deviceId(device.getId()).device(device)
                    .deviceGroupId(id).membershipStatus("ACTIVE").build());
        }
        Assignment original = em.persist(Assignment.builder().resourceRef(1L).entraGroupId(groupId)
                .deviceGroupRef(10L).applicationResourceLocationOrgUnitId("A").build());
        em.persist(FlattenedDeviceAssignment.builder().assignmentId(original.getId()).resourceRef(1L)
                .applicationResourceLocationOrgUnitId("A").deviceRef(device.getId()).assignmentViaGroupRef(10L)
                .deviceEntraMembership(DeviceEntraMembership.builder().deviceEntraId(device.getDataObjectId())
                        .resourceEntraId(groupId).membershipStatus(MembershipStatus.ACTIVE)
                        .entraStatus(EntraMembershipSyncStatus.NOT_SENT).build()).build());
        Assignment incoming = Assignment.builder().resourceRef(1L).deviceGroupRef(20L)
                .applicationResourceLocationOrgUnitId("B").build();

        assertThat(service.validateAssignmentCapacity(incoming)).isFalse();
        schoolB.setResourceLimit(1L);
        assertThat(service.validateAssignmentCapacity(incoming)).isTrue();
        incoming.setApplicationResourceLocationOrgUnitId("A");
        assertThat(service.validateAssignmentCapacity(incoming)).isTrue();
    }

    @Test
    void previousEntraGroupStillCountsForTheSameResource() {
        resource.setResourceLimit(1L);
        assignUser(userId, UUID.randomUUID(), "A");

        assertThat(service.validateAssignmentCapacity(directUser("A"))).isTrue();
    }

    @Test
    void sharedEntraGroupDoesNotGrantCapacityAcrossResources() {
        resource.setResourceLimit(0L);
        em.persist(Resource.builder().id(2L).resourceId("another").identityProviderGroupObjectId(groupId).build());
        assignUser(userId, groupId, "A").setResourceRef(2L);

        assertThat(service.validateAssignmentCapacity(directUser("A"))).isFalse();
    }

    @Test
    void terminatedAssignmentWithActiveMembershipDoesNotGrantCapacity() {
        resource.setResourceLimit(0L);
        assignUser(userId, groupId, "A").setAssignmentTerminationDate(new Date());

        assertThat(service.validateAssignmentCapacity(directUser("A"))).isFalse();
    }

    @Test
    void inactiveMembershipDoesNotGrantCapacity() {
        resource.setResourceLimit(0L);
        assignUser(userId, groupId, "A").getUserEntraMembership().setMembershipStatus(MembershipStatus.INACTIVE);

        assertThat(service.validateAssignmentCapacity(directUser("A"))).isFalse();
    }

    private ApplicationResourceLocation location(long id, String orgUnitId) {
        return ApplicationResourceLocation.builder().id(id).applicationResourceId(1L).resourceId("app")
                .orgUnitId(orgUnitId).orgUnitName(orgUnitId).resourceLimit(1L).numberOfResourcesAssigned(0L).build();
    }

    private Assignment directUser(String location) {
        return Assignment.builder().resourceRef(1L).userRef(1L).entraUserId(userId)
                .entraGroupId(groupId).applicationResourceLocationOrgUnitId(location).build();
    }

    private FlattenedAssignment assignUser(UUID user, UUID group, String location) {
        return em.persist(FlattenedAssignment.builder().assignmentId(user.getLeastSignificantBits())
                .resourceRef(1L).applicationResourceLocationOrgUnitId(location)
                .userEntraMembership(UserEntraMembership.builder().userEntraId(user).resourceEntraId(group)
                        .membershipStatus(MembershipStatus.ACTIVE).entraStatus(EntraMembershipSyncStatus.SENT)
                        .build()).build());
    }

    private void addRoleMember(long id, UUID user, String status) {
        em.persist(new Membership("10_" + id, 10L, id, user, status, new Date()));
    }
}
