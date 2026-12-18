package no.fintlabs.assignment.device.projection;

import no.fintlabs.assignment.device.entra.DeviceEntraMembership;
import no.fintlabs.entra.membership.MembershipStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FlattenedDeviceAssignmentRepository extends JpaRepository<FlattenedDeviceAssignment, Long>, JpaSpecificationExecutor<FlattenedDeviceAssignment> {
    List<FlattenedDeviceAssignment> findByAssignmentIdAndTerminationDateIsNull(Long assignmentId);


    List<FlattenedDeviceAssignment> findByDeviceRefAndAssignmentViaGroupRefAndTerminationDateIsNull(Long deviceRef, Long deviceGroupRef);


    List<FlattenedDeviceAssignment> findByDeviceRefAndTerminationDateIsNull(Long deviceRef);

    String ASSIGNMENTS_FOR_RESOURCE = """
            FROM FlattenedDeviceAssignment fa
            JOIN fa.deviceEntraMembership membership
            WHERE fa.resourceRef = :resourceRef
            AND fa.terminationDate IS NULL
            AND membership.membershipStatus = :membershipStatus
            """;

    @Query("SELECT COUNT(DISTINCT membership.deviceEntraId) " + ASSIGNMENTS_FOR_RESOURCE)
    long countDistinctAssigneesByResourceRefAndMembershipStatus(
            @Param("resourceRef") Long resourceRef,
            @Param("membershipStatus") MembershipStatus membershipStatus);

    @Query("SELECT COUNT(DISTINCT membership.deviceEntraId) " + ASSIGNMENTS_FOR_RESOURCE +
            "AND fa.applicationResourceLocationOrgUnitId = :orgUnitId")
    long countDistinctAssigneesByResourceRefAndOrgUnitIdAndMembershipStatus(
            @Param("resourceRef") Long resourceRef,
            @Param("orgUnitId") String orgUnitId,
            @Param("membershipStatus") MembershipStatus membershipStatus);

    String ASSIGNMENTS_IN_SCOPE = ASSIGNMENTS_FOR_RESOURCE +
            "AND (:orgUnitId IS NULL OR fa.applicationResourceLocationOrgUnitId = :orgUnitId) ";

    @Query("""
            SELECT COUNT(DISTINCT device.dataObjectId)
            FROM DeviceGroupMembership member
            JOIN member.device device
            WHERE member.deviceGroupId = :deviceGroupRef
            AND member.membershipStatus = 'ACTIVE'
            AND device.dataObjectId IS NOT NULL
            AND NOT EXISTS (
                SELECT 1
            """ + ASSIGNMENTS_IN_SCOPE + "AND membership.deviceEntraId = device.dataObjectId)")
    long countNewDeviceGroupAssignees(@Param("deviceGroupRef") Long deviceGroupRef,
                                      @Param("resourceRef") Long resourceRef,
                                      @Param("orgUnitId") String orgUnitId,
                                      @Param("membershipStatus") MembershipStatus membershipStatus);

    boolean existsByDeviceEntraMembershipAndTerminationDateIsNull(DeviceEntraMembership deviceEntraMembership);

    void deleteAllByDeviceRef(Long deviceRef);
}
