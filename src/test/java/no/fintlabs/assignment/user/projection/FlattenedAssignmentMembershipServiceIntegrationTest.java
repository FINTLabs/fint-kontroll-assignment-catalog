package no.fintlabs.assignment.user.projection;

import no.fintlabs.DatabaseIntegrationTest;
import no.fintlabs.assignment.user.entra.UserEntraMembershipPublisher;
import no.fintlabs.assignment.Assignment;
import no.fintlabs.enforcement.LicenseEnforcementService;
import no.fintlabs.membership.Membership;
import no.fintlabs.membership.MembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

@DataJpaTest
@Testcontainers
@Import({FlattenedAssignmentService.class,
        FlattenedAssignmentMapper.class,
        FlattenedAssignmentMembershipService.class
})
public class FlattenedAssignmentMembershipServiceIntegrationTest extends DatabaseIntegrationTest {

    @Autowired
    private FlattenedAssignmentMembershipService flattenedAssignmentMembershipService;
    @Autowired
    private FlattenedAssignmentService flattenedAssignmentService;
    @Autowired
    private MembershipRepository membershipRepository;
    @MockitoBean
    private UserEntraMembershipPublisher assigmentEntityProducerService;
    @MockitoBean
    private LicenseEnforcementService licenseEnforcementService;

    private Membership activeMembership, inactiveMembership;
    private UUID activeUserObjectId, inactiveUserObjectId, groupObjectId;
    private Assignment assignment;
    private List<FlattenedAssignment> existingAssignments;

    @BeforeEach
    public void setUp() {

        activeUserObjectId = UUID.randomUUID();
        inactiveUserObjectId = UUID.randomUUID();
        groupObjectId = UUID.randomUUID();

        existingAssignments = new ArrayList<>();
        activeMembership = new Membership();
        activeMembership.setId("1_10");
        activeMembership.setRoleId(1L);
        activeMembership.setMemberId(10L);
        activeMembership.setIdentityProviderUserObjectId(activeUserObjectId);
        activeMembership.setMemberStatus("ACTIVE");

        inactiveMembership = new Membership();
        inactiveMembership.setId("1_20");
        inactiveMembership.setRoleId(1L);
        inactiveMembership.setMemberId(20L);
        inactiveMembership.setIdentityProviderUserObjectId(inactiveUserObjectId);
        inactiveMembership.setMemberStatus("INACTIVE");

        membershipRepository.save(activeMembership);
        membershipRepository.save(inactiveMembership);

        assignment = new Assignment();
        assignment.setId(1L);
        assignment.setRoleRef(1L);
        assignment.setResourceRef(15L);
        assignment.setEntraGroupId(groupObjectId);


        FlattenedAssignment flattenedAssignment1 = new FlattenedAssignment();
        flattenedAssignment1.setId(1000L);
        flattenedAssignment1.setUserRef(10L);
        flattenedAssignment1.setIdentityProviderUserObjectId(activeUserObjectId);
        flattenedAssignment1.setIdentityProviderGroupObjectId(groupObjectId);
        flattenedAssignment1.setAssignmentId(1L);
        flattenedAssignment1.setResourceRef(15L);
        flattenedAssignment1.setAssignmentViaRoleRef(1L);

        FlattenedAssignment flattenedAssignment2 = new FlattenedAssignment();
        flattenedAssignment2.setId(1001L);
        flattenedAssignment2.setUserRef(20L);
        flattenedAssignment2.setIdentityProviderUserObjectId(inactiveUserObjectId);
        flattenedAssignment2.setIdentityProviderGroupObjectId(groupObjectId);
        flattenedAssignment2.setAssignmentId(1L);
        flattenedAssignment2.setResourceRef(15L);
        flattenedAssignment2.setAssignmentViaRoleRef(1L);

        existingAssignments.add(flattenedAssignment1);
        existingAssignments.add(flattenedAssignment2);
    }

    @Test
    public void testCreateFlattenedAssignmentsForNewRoleAssignment_withOneActiveMembership_shouldReturnOneFlattenedAssignment() {

        List<FlattenedAssignment> flattenedAssignments = flattenedAssignmentMembershipService.createFlattenedAssignmentsForNewRoleAssignment(assignment);

        assertThat(flattenedAssignments.size()).isEqualTo(1);
        assertThat(flattenedAssignments.getFirst().getUserRef()).isEqualTo(10L);
    }

    @Test
    public void testCreateOrUpdateFlattenedAssignmentsForExistingAssignment_shouldReturnFlattenedAssignmentWithTerminationDateSet() {

        List<FlattenedAssignment> flattenedAssignments =
                flattenedAssignmentMembershipService.createOrUpdateFlattenedAssignmentsForExistingAssignment(assignment, existingAssignments);

        assertThat(flattenedAssignments.size()).isEqualTo(1);
        assertThat(flattenedAssignments.getFirst().getUserRef()).isEqualTo(20L);
        assertThat(flattenedAssignments.getFirst().getAssignmentTerminationDate()).isNotNull();
    }

    @Test
    public void testCreateOrUpdateFlattenedAssignmentsWithNoExistingAssignments_shouldReturnOneFlattenedAssignmentWithNoTerminationDate() {

        List<FlattenedAssignment> emptyAssignmentList = new ArrayList<>();
        List<FlattenedAssignment> flattenedAssignments = flattenedAssignmentMembershipService.createOrUpdateFlattenedAssignmentsForExistingAssignment(assignment, emptyAssignmentList);

        assertThat(flattenedAssignments.size()).isEqualTo(1);
        assertThat(flattenedAssignments.getFirst().getUserRef()).isEqualTo(10L);
        assertThat(flattenedAssignments.getFirst().getAssignmentTerminationDate()).isNull();
    }
}
