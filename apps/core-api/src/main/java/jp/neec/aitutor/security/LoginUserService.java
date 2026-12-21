package jp.neec.aitutor.security;

import jp.neec.aitutor.user.AppUserService;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/**
 * Google ログイン成功時に呼ばれ、app_user へ登録・更新する。
 * scope に openid を含むので OAuth2UserService ではなく OidcUserService を拡張する。
 */
@Component
public class LoginUserService extends OidcUserService {

    private final AppUserService appUserService;
    private final AllowedDomain allowedDomain;

    public LoginUserService(AppUserService appUserService, AllowedDomain allowedDomain) {
        this.appUserService = appUserService;
        this.allowedDomain = allowedDomain;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = super.loadUser(userRequest);
        // 利用ドメイン外のアカウントは登録せずに拒否する
        if (!allowedDomain.allows(oidcUser)) {
            throw new OAuth2AuthenticationException(new OAuth2Error("domain_not_allowed",
                    "利用できるのは " + allowedDomain.domain() + " のアカウントだけです", null));
        }
        appUserService.upsertOnLogin(
                oidcUser.getSubject(),
                oidcUser.getEmail(),
                oidcUser.getFullName());
        return oidcUser;
    }
}
