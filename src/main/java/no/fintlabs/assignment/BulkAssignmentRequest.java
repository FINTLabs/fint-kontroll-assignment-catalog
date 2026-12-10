package no.fintlabs.assignment;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record BulkAssignmentRequest(
        @NotBlank String organizationUnitId,
        @NotEmpty List<@NotNull @Positive Long> resourceRefs,
        @NotNull AssigneeType assigneeType,
        @NotEmpty List<@NotNull @Positive Long> assigneeRefs
) {
    public enum AssigneeType {
        USER,
        ROLE,
        DEVICE_GROUP
    }

    @AssertTrue(message = "Either resourceRefs or assigneeRefs must contain exactly one id")
    @JsonIgnore
    public boolean isOneSideSingular() {
        return resourceRefs == null || assigneeRefs == null
                || resourceRefs.size() == 1 || assigneeRefs.size() == 1;
    }

    @AssertTrue(message = "resourceRefs and assigneeRefs must not contain duplicate ids")
    @JsonIgnore
    public boolean isWithoutDuplicateRefs() {
        return resourceRefs == null || assigneeRefs == null
                || resourceRefs.stream().distinct().count() == resourceRefs.size()
                && assigneeRefs.stream().distinct().count() == assigneeRefs.size();
    }
}
