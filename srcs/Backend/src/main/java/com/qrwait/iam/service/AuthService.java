package com.qrwait.iam.service;

import com.qrwait.common.config.CacheConfig;
import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.common.util.TokenGenerator;
import com.qrwait.iam.dto.AuthDtos.*;
import com.qrwait.iam.entity.RefreshToken;
import com.qrwait.iam.entity.User;
import com.qrwait.iam.entity.UserRole;
import com.qrwait.iam.repository.RefreshTokenRepository;
import com.qrwait.iam.repository.UserRepository;
import com.qrwait.iam.security.GoogleTokenVerifier;
import com.qrwait.iam.security.GoogleTokenVerifier.GoogleUserInfo;
import com.qrwait.iam.security.JwtService;
import com.qrwait.organization.entity.Branch;
import com.qrwait.organization.entity.Organization;
import com.qrwait.organization.repository.OrganizationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Module M1: Dang ky, Dang nhap Email/Google SSO, Gia han & Thu hoi JWT (FR-001, FR-002).
 */
@Service
public class AuthService {

    private static final int MAX_FAILED_LOGIN_ATTEMPTS = 5;

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final GoogleTokenVerifier googleTokenVerifier;
    private final CacheManager cacheManager;
    private final long refreshExpirationMs;

    public AuthService(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            GoogleTokenVerifier googleTokenVerifier,
            CacheManager cacheManager,
            @Value("${app.jwt.refresh-expiration-ms}") long refreshExpirationMs) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.googleTokenVerifier = googleTokenVerifier;
        this.cacheManager = cacheManager;
        this.refreshExpirationMs = refreshExpirationMs;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        String email = normalizeEmail(req.email());
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException(ErrorCode.ERR_DUPLICATE_RESOURCE,
                    "Email nay da duoc su dung. Vui long dang nhap hoac su dung email khac.");
        }
        validatePasswordStrength(req.password());

        Organization org = createOrganization(req.organizationName().trim());
        User owner = new User();
        owner.setOrganization(org);
        owner.setDisplayName(req.displayName().trim());
        owner.setEmail(email);
        owner.setPasswordHash(passwordEncoder.encode(req.password()));
        owner.setRole(UserRole.OWNER);
        owner.setActive(true);
        owner = userRepository.save(owner);

        return issueTokens(owner);
    }

    @Transactional
    public AuthResponse login(LoginRequest req) {
        String email = normalizeEmail(req.email());
        Cache attemptsCache = cacheManager.getCache(CacheConfig.CACHE_LOGIN_ATTEMPTS);
        Integer failedCount = attemptsCache != null ? attemptsCache.get(email, Integer.class) : null;
        if (failedCount != null && failedCount >= MAX_FAILED_LOGIN_ATTEMPTS) {
            throw new BusinessException(ErrorCode.ERR_TOO_MANY_LOGIN_ATTEMPTS);
        }

        User user = userRepository.findWithBranchesByEmailIgnoreCase(email).orElse(null);
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            if (attemptsCache != null) {
                int nextCount = (failedCount == null ? 0 : failedCount) + 1;
                attemptsCache.put(email, nextCount);
            }
            throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS);
        }

        if (!user.isActive()) {
            throw new BusinessException(ErrorCode.ERR_ACCOUNT_DISABLED);
        }

        if (attemptsCache != null) {
            attemptsCache.evict(email);
        }
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse loginWithGoogle(GoogleLoginRequest req) {
        GoogleUserInfo googleUser = googleTokenVerifier.verify(req.idToken());
        String email = normalizeEmail(googleUser.email());

        User user = userRepository.findWithBranchesByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            String orgName = (req.organizationName() != null && !req.organizationName().isBlank())
                    ? req.organizationName().trim()
                    : googleUser.displayName() + " Organization";
            Organization org = createOrganization(orgName);

            user = new User();
            user.setOrganization(org);
            user.setDisplayName(googleUser.displayName());
            user.setEmail(email);
            user.setPasswordHash(passwordEncoder.encode(TokenGenerator.nextHexToken(24)));
            user.setRole(UserRole.OWNER);
            user.setActive(true);
            user = userRepository.save(user);
        } else if (!user.isActive()) {
            throw new BusinessException(ErrorCode.ERR_ACCOUNT_DISABLED);
        }

        return issueTokens(user);
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest req) {
        String tokenHash = TokenGenerator.sha256Hex(req.refreshToken().trim());
        RefreshToken existing = refreshTokenRepository.findWithUserByTokenHash(tokenHash)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS,
                        "Phien dang nhap khong hop le hoac da bi thu hoi."));

        if (existing.getExpiresAt().isBefore(Instant.now())) {
            refreshTokenRepository.delete(existing);
            throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS,
                    "Refresh token da het han. Vui long dang nhap lai.");
        }

        User user = existing.getUser();
        if (!user.isActive()) {
            refreshTokenRepository.deleteByUserId(user.getId());
            throw new BusinessException(ErrorCode.ERR_ACCOUNT_DISABLED);
        }

        refreshTokenRepository.delete(existing);
        return issueTokens(user);
    }

    @Transactional
    public void logout(UUID userId, RefreshTokenRequest req) {
        String tokenHash = TokenGenerator.sha256Hex(req.refreshToken().trim());
        refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(rt -> {
            if (rt.getUser().getId().equals(userId)) {
                refreshTokenRepository.delete(rt);
            }
        });
    }

    public static void validatePasswordStrength(String password) {
        if (password == null || password.length() < 8) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Mat khau phai co it nhat 8 ky tu, gom it nhat 1 chu cai va 1 chu so.");
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Mat khau phai gom it nhat 1 chu cai va 1 chu so.");
        }
    }

    private Organization createOrganization(String name) {
        Organization org = new Organization();
        org.setName(name);
        org.setTimezone("Asia/Ho_Chi_Minh");
        org.setActive(true);
        return organizationRepository.save(org);
    }

    private AuthResponse issueTokens(User user) {
        List<UUID> branchIds = user.getBranches() == null
                ? List.of()
                : user.getBranches().stream().map(Branch::getId).toList();
        String accessToken = jwtService.generateAccessToken(user, branchIds);

        String rawRefreshToken = TokenGenerator.nextHexToken(32);
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(user);
        refreshToken.setTokenHash(TokenGenerator.sha256Hex(rawRefreshToken));
        refreshToken.setExpiresAt(Instant.now().plusMillis(refreshExpirationMs));
        refreshTokenRepository.save(refreshToken);

        return new AuthResponse(accessToken, rawRefreshToken, UserSummaryDto.from(user));
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }
}
