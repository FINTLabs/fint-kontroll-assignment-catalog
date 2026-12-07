package no.fintlabs.role;

import no.fintlabs.DatabaseIntegrationTest;
import no.fintlabs.applicationresourcelocation.ApplicationResourceLocationService;
import no.fintlabs.assignment.user.entra.UserEntraMembershipPublisher;
import no.fintlabs.assignment.Assignment;
import no.fintlabs.assignment.AssignmentCreationService;
import no.fintlabs.assignment.AssignmentRepository;
import no.fintlabs.assignment.AssignmentResourceEnricher;
import no.fintlabs.assignment.AssignmentService;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentMapper;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentMembershipService;
import no.fintlabs.assignment.user.projection.FlattenedAssignmentService;
import no.fintlabs.assignment.device.projection.FlattenedDeviceAssignmentService;
import no.fintlabs.enforcement.LicenseEnforcementService;
import no.fintlabs.opa.OpaService;
import no.fintlabs.resource.Resource;
import no.fintlabs.resource.ResourceAssignmentValidator;
import no.fintlabs.resource.ResourceRepository;
import no.fintlabs.user.User;
import no.fintlabs.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

@DataJpaTest
@Testcontainers
@Import({AssignmentRoleService.class, AssignmentService.class, AssignmentCreationService.class, AssignmentResourceEnricher.class, FlattenedAssignmentService.class, FlattenedAssignmentMapper.class, FlattenedAssignmentMembershipService.class, UserEntraMembershipPublisher.class})
public class AssignmentRoleServiceIntegrationTest extends DatabaseIntegrationTest {

    @Autowired
    private AssignmentRoleService assignmentRoleService;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private FlattenedAssignmentService flattenedAssignmentService;

    @MockBean
    private FlattenedDeviceAssignmentService flattenedDeviceAssignmentService;

    @MockBean
    private ApplicationResourceLocationService applicationResourceLocationService;

    @MockBean
    private UserEntraMembershipPublisher assigmentEntityProducerService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AssignmentRepository assignmentRepository;

    @MockBean
    private OpaService opaService;

    @Autowired
    private ResourceRepository resourceRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockBean
    private LicenseEnforcementService licenseEnforcementService;

    @MockBean
    private ResourceAssignmentValidator resourceAssignmentValidator;

    @Test
    public void shouldFindRoleResourcesNotDeleted() {
        Resource resource = Resource.builder()
                .id(1L)
                .resourceId("1")
                .resourceType("ALLTYPES")
                .resourceName("Test resource")
                .build();

        resourceRepository.save(resource);

        User user = User.builder()
                .id(123L)
                .firstName("Test")
                .lastName("Testesen")
                .userName("test")
                .organisationUnitId("555")
                .userType("ALLTYPES")
                .status("ACTIVE")
                .build();

        userRepository.save(user);

        Role role = Role.builder()
                .id(1L)
                .roleType("ALLTYPES")
                .roleName("test role")
                .organisationUnitId("555")
                .organisationUnitName("test orgunit")
                .build();
        roleRepository.save(role);

        Assignment assignment = Assignment.builder()
                .entraGroupId(UUID.randomUUID())
                .assignmentId("123")
                .assignerUserName("not-deleted")
                .assignmentRemovedDate(null)
                .userRef(123L)
                .resourceRef(1L)
                .roleRef(1L)
                .build();
        assignmentRepository.save(assignment);


        RoleSpecificationBuilder builder = new RoleSpecificationBuilder(1L, "ALLTYPES", List.of("555"), List.of("555"), null, null);
        Page<AssignmentRole> usersPage = assignmentRoleService.findBySearchCriteria(1L, builder.build(), Pageable.unpaged());

        assertThat(usersPage.getTotalElements()).isEqualTo(1);
    }

    @Test
    public void shouldFindRoleResources_filterRoleIds() {
        Resource resource = Resource.builder()
                .id(1L)
                .resourceId("1")
                .resourceType("ALLTYPES")
                .resourceName("Test resource")
                .build();

        resourceRepository.save(resource);

        User user = User.builder()
                .id(123L)
                .firstName("Test")
                .lastName("Testesen")
                .userName("test")
                .organisationUnitId("555")
                .userType("ALLTYPES")
                .status("ACTIVE")
                .build();

        userRepository.save(user);

        Role role1 = Role.builder()
                .id(1L)
                .roleType("ALLTYPES")
                .roleName("test role")
                .organisationUnitId("555")
                .organisationUnitName("test orgunit")
                .build();
        roleRepository.save(role1);

        Role role2 = Role.builder()
                .id(2L)
                .roleType("ALLTYPES")
                .roleName("test role2")
                .organisationUnitId("555")
                .organisationUnitName("test orgunit")
                .build();
        roleRepository.save(role2);

        Assignment assignment1 = Assignment.builder()
                .entraGroupId(UUID.randomUUID())
                .assignerUserName("not-deleted")
                .assignmentRemovedDate(null)
                .userRef(123L)
                .resourceRef(1L)
                .roleRef(1L)
                .build();
        assignmentRepository.save(assignment1);

        Assignment assignment2 = Assignment.builder()
                .entraGroupId(UUID.randomUUID())
                .assignerUserName("not-deleted2")
                .assignmentRemovedDate(null)
                .userRef(123L)
                .resourceRef(1L)
                .roleRef(2L)
                .build();
        assignmentRepository.save(assignment2);


        RoleSpecificationBuilder builder = new RoleSpecificationBuilder(1L, "ALLTYPES", List.of("555"), List.of("555"), List.of(2L), null);
        Page<AssignmentRole> resourceAssignments = assignmentRoleService.findBySearchCriteria(1L, builder.build(), Pageable.unpaged());

        assertThat(resourceAssignments.getTotalElements()).isEqualTo(1);

        AssignmentRole assignmentRole = resourceAssignments.getContent().get(0);

        assertThat(assignmentRole.getRoleName()).isEqualTo("test role2");
        assertThat(assignmentRole.getRoleType()).isEqualTo("ALLTYPES");
        assertThat(assignmentRole.getAssignmentRef()).isEqualTo(assignment2.getId());
        assertThat(assignmentRole.getAssignerUsername()).isEqualTo("not-deleted2");
        assertThat(assignmentRole.getOrganisationUnitId()).isEqualTo("555");
        assertThat(assignmentRole.getOrganisationUnitName()).isEqualTo("test orgunit");
    }

    @Test
    public void shouldNotFindRoleResourcesDeleted() {
        Resource resource = Resource.builder()
                .id(1L)
                .resourceId("1")
                .resourceType("ALLTYPES")
                .resourceName("Test resource")
                .build();

        resourceRepository.save(resource);

        User user = User.builder()
                .id(123L)
                .firstName("Test")
                .lastName("Testesen")
                .userName("test")
                .organisationUnitId("555")
                .userType("ALLTYPES")
                .status("ACTIVE")
                .build();

        userRepository.save(user);

        Role role = Role.builder()
                .id(1L)
                .roleType("ALLTYPES")
                .roleName("test role")
                .organisationUnitId("555")
                .organisationUnitName("test orgunit")
                .build();
        roleRepository.save(role);

        Assignment assignment = Assignment.builder()
                .entraGroupId(UUID.randomUUID())
                .assignmentId("123")
                .assignerUserName("deleted")
                .assignmentRemovedDate(new Date())
                .userRef(123L)
                .resourceRef(1L)
                .roleRef(1L)
                .build();
        assignmentRepository.save(assignment);


        RoleSpecificationBuilder builder = new RoleSpecificationBuilder(1L, "ALLTYPES", List.of("555"), List.of("555"), null, null);
        Page<AssignmentRole> usersPage = assignmentRoleService.findBySearchCriteria(1L, builder.build(), Pageable.unpaged());

        assertThat(usersPage.getTotalElements()).isEqualTo(0);
    }

}
