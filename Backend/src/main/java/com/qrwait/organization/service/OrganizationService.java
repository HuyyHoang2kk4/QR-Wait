package com.qrwait.organization.service;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.common.util.TokenGenerator;
import com.qrwait.organization.dto.OrgDtos.*;
import com.qrwait.organization.entity.Organization;
import com.qrwait.organization.repository.OrganizationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

/**
 * Module M2: Ho so to chuc & Upload Logo thuong hieu (FR-005).
 */
@Service
public class OrganizationService {

    private static final long MAX_LOGO_BYTES = 2L * 1024 * 1024;
    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/svg+xml", ".svg"
    );

    private final OrganizationRepository organizationRepository;
    private final String storageBaseUrl;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            @Value("${app.storage.base-url:http://localhost:8080/uploads}") String storageBaseUrl) {
        this.organizationRepository = organizationRepository;
        this.storageBaseUrl = storageBaseUrl.endsWith("/")
                ? storageBaseUrl.substring(0, storageBaseUrl.length() - 1)
                : storageBaseUrl;
    }

    @Transactional(readOnly = true)
    public OrganizationDto getMyOrganization(UUID orgId) {
        return OrganizationDto.from(requireOrg(orgId));
    }

    @Transactional
    public OrganizationDto updateOrganization(UUID orgId, UpdateOrganizationRequest req) {
        try {
            ZoneId.of(req.timezone().trim());
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Mui gio (timezone) khong hop le theo chuan IANA (vd: Asia/Ho_Chi_Minh).");
        }
        Organization org = requireOrg(orgId);
        org.setName(req.name().trim());
        org.setTimezone(req.timezone().trim());
        return OrganizationDto.from(organizationRepository.save(org));
    }

    @Transactional
    public String uploadLogo(UUID orgId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT, "Vui long chon tep anh logo.");
        }
        if (file.getSize() > MAX_LOGO_BYTES) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT, "Kich thuoc anh logo khong duoc vuot qua 2MB.");
        }
        String contentType = file.getContentType();
        String ext = contentType == null ? null : ALLOWED_CONTENT_TYPES.get(contentType.toLowerCase());
        if (ext == null) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT, "Chi ho tro dinh dang anh JPG, PNG hoac SVG.");
        }

        Organization org = requireOrg(orgId);
        String filename = "logo-" + orgId + "-" + TokenGenerator.nextHexToken(6) + ext;
        Path uploadDir = Path.of("uploads", "logos");
        try {
            Files.createDirectories(uploadDir);
            Files.write(uploadDir.resolve(filename), file.getBytes());
        } catch (IOException ex) {
            throw new IllegalStateException("Khong the luu tep logo.", ex);
        }

        String logoUrl = storageBaseUrl + "/logos/" + filename;
        org.setLogoUrl(logoUrl);
        organizationRepository.save(org);
        return logoUrl;
    }

    private Organization requireOrg(UUID orgId) {
        return organizationRepository.findById(orgId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_RESOURCE_NOT_FOUND,
                        "Khong tim thay thong tin to chuc."));
    }
}
