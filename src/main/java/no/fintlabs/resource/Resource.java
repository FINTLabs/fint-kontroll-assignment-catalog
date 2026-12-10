package no.fintlabs.resource;

import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import net.minidev.json.annotate.JsonIgnore;
import no.fintlabs.assignment.Assignment;
import no.fintlabs.audit.AuditEntity;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Getter
@Setter
@ToString
@Slf4j
@Entity
@Table(name = "AssignmentResources")
@AttributeOverrides({
        @AttributeOverride(name = "createdDate", column = @Column(name = "created_date", updatable = false)),
        @AttributeOverride(name = "createdBy", column = @Column(name = "created_by", updatable = false))
})
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PUBLIC, force = true)
@Builder
public class Resource extends AuditEntity {

    @Id
    private Long id;
    private String resourceId;
    private String groupObjectId;
    private UUID identityProviderGroupObjectId;
    private String identityProviderGroupName;
    private String resourceName;
    private String resourceType;
    private String licenseEnforcement;
    @Column(name = "number_of_resources_assigned", nullable = false)
    @Builder.Default
    private Long numberOfResourcesAssigned = 0L;
    private Long resourceLimit;
    @Column(nullable = false)
    @Builder.Default
    private String status = "ACTIVE";

    @OneToMany(mappedBy = "resource",
            fetch = FetchType.LAZY,
            cascade = {CascadeType.MERGE})
    @JsonManagedReference(value = "resource-assignment")
    @JsonIgnore
    @ToString.Exclude
    @Builder.Default
    private Set<Assignment> assignments = new HashSet<>();

    @PrePersist
    private void initializeAssignedCount() {
        if (numberOfResourcesAssigned == null) {
            numberOfResourcesAssigned = 0L;
        }
    }

    public AssignmentResource toSimpleResource() {
        return AssignmentResource
                .builder()
                .id(id)
                .resourceId(resourceId)
                .resourceName(resourceName)
                .resourceType(resourceType)
                .licenseEnforcement(licenseEnforcement)
                .build();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final Resource resource = (Resource) o;
        return Objects.equals(id, resource.id) && Objects.equals(resourceId, resource.resourceId) && Objects.equals(groupObjectId, resource.groupObjectId) &&
               Objects.equals(identityProviderGroupObjectId, resource.identityProviderGroupObjectId) && Objects.equals(identityProviderGroupName, resource.identityProviderGroupName)
                && Objects.equals(resourceName, resource.resourceName) &&
               Objects.equals(resourceType, resource.resourceType) && Objects.equals(licenseEnforcement, resource.licenseEnforcement) &&
                Objects.equals(status, resource.status);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, resourceId, groupObjectId, identityProviderGroupObjectId, identityProviderGroupName, resourceName, resourceType, licenseEnforcement, status);
    }
}
