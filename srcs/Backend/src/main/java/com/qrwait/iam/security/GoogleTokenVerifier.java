package com.qrwait.iam.security;

import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * Xac thuc Google OAuth2 ID Token voi endpoint tokeninfo cua Google Identity Services.
 */
@Component
public class GoogleTokenVerifier {

    public record GoogleUserInfo(String email, String displayName) {}

    private final RestClient restClient;
    private final String googleClientId;

    public GoogleTokenVerifier(@Value("${app.google.client-id:}") String googleClientId) {
        this.restClient = RestClient.create();
        this.googleClientId = googleClientId == null ? "" : googleClientId.trim();
    }

    @SuppressWarnings("unchecked")
    public GoogleUserInfo verify(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS, "Google ID Token khong hop le.");
        }
        try {
            Map<String, Object> payload = restClient.get()
                    .uri("https://oauth2.googleapis.com/tokeninfo?id_token={idToken}", idToken)
                    .retrieve()
                    .body(Map.class);
            if (payload == null) {
                throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS, "Khong xac thuc duoc Google ID Token.");
            }
            Object emailObj = payload.get("email");
            Object verifiedObj = payload.get("email_verified");
            if (emailObj == null || !"true".equalsIgnoreCase(String.valueOf(verifiedObj))) {
                throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS, "Tai khoan Google chua xac thuc email.");
            }
            if (!googleClientId.isEmpty() && !googleClientId.equals(String.valueOf(payload.get("aud")))) {
                throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS, "Google Client ID khong khop.");
            }
            String email = emailObj.toString().trim().toLowerCase();
            String name = payload.get("name") != null ? payload.get("name").toString().trim() : email;
            return new GoogleUserInfo(email, name);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.ERR_INVALID_CREDENTIALS, "Xac thuc Google OAuth2 that bai.");
        }
    }
}
