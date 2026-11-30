package com.qrwait.iam.dto;

import com.qrwait.iam.entity.User;
import com.qrwait.iam.entity.UserRole;
import com.qrwait.organization.entity.Branch;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * DTO cho Module M1 (Auth & IAM).
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 100) String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotBlank @Size(min = 2, max = 100) String displayName,
            @NotBlank @Size(min = 2, max = 100) String organizationName
    ) {}

    public record LoginRequest(
            @NotBlank @Email @Size(max = 100) String email,
            @NotBlank String password
    ) {}

    public record GoogleLoginRequest(
            @NotBlank String idToken,
            @Size(max = 100) String organizationName
    ) {}

    public record RefreshTokenRequest(
            @NotBlank String refreshToken
    ) {}

    public record UserSummaryDto(
            UUID id,
            UUID organizationId,
            String displayName,
            String email,
            UserRole role,
            boolean isActive,
            List<UUID> branchIds
    ) {
        public static UserSummaryDto from(User user) {
            List<UUID> branchIds = user.getBranches() == null
                    ? List.of()
                    : user.getBranches().stream()
                            .map(Branch::getId)
                            .sorted(Comparator.comparing(UUID::toString))
                            .toList();
            return new UserSummaryDto(
                    user.getId(),
                    user.getOrganization() != null ? user.getOrganization().getId() : null,
                    user.getDisplayName(),
                    user.getEmail(),
                    user.getRole(),
                    user.isActive(),
                    branchIds
            );
        }
    }

    public record AuthResponse(
            String accessToken,
            String refreshToken,
            UserSummaryDto user
    ) {}

    public record CreateUserRequest(
            @NotBlank @Size(min = 2, max = 100) String displayName,
            @NotBlank @Email @Size(max = 100) String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotNull UserRole role,
            List<UUID> branchIds
    ) {}

    public record UpdateUserStatusRequest(
            @NotNull Boolean isActive
    ) {}
}
