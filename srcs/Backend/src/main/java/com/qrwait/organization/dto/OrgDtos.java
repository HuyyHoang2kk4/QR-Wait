package com.qrwait.organization.dto;

import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.entity.Organization;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.UUID;

/**
 * DTO cho Module M2 (Organization & Branch).
 */
public final class OrgDtos {

    private OrgDtos() {
    }

    public record OrganizationDto(
            UUID id,
            String name,
            String logoUrl,
            String timezone,
            boolean isActive,
            Instant createdAt
    ) {
        public static OrganizationDto from(Organization org) {
            return new OrganizationDto(
                    org.getId(),
                    org.getName(),
                    org.getLogoUrl(),
                    org.getTimezone(),
                    org.isActive(),
                    org.getCreatedAt()
            );
        }
    }

    public record UpdateOrganizationRequest(
            @NotBlank @Size(min = 2, max = 100) String name,
            @NotBlank @Size(max = 50) String timezone
    ) {}

    public record BranchDto(
            UUID id,
            UUID organizationId,
            String name,
            String address,
            double latitude,
            double longitude,
            boolean isGeoEnabled,
            int gpsRadiusMeters,
            boolean ttsEnabled,
            boolean isActive,
            Instant createdAt
    ) {
        public static BranchDto from(Branch branch) {
            return new BranchDto(
                    branch.getId(),
                    branch.getOrganization().getId(),
                    branch.getName(),
                    branch.getAddress(),
                    branch.getLatitude(),
                    branch.getLongitude(),
                    branch.isGeoEnabled(),
                    branch.getGpsRadiusMeters(),
                    branch.isTtsEnabled(),
                    branch.isActive(),
                    branch.getCreatedAt()
            );
        }
    }

    public record UpsertBranchRequest(
            @NotBlank @Size(min = 2, max = 100) String name,
            @NotBlank @Size(min = 3, max = 255) String address,
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
    ) {}

    public record UpdateGeoConfigRequest(
            @NotNull Boolean isGeoEnabled,
            @NotNull @Min(30) @Max(500) Integer gpsRadiusMeters
    ) {}

    public record UpdateTtsConfigRequest(
            @NotNull Boolean ttsEnabled
    ) {}
}
