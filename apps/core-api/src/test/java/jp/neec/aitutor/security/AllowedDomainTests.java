package jp.neec.aitutor.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/** 利用ドメインの判定: ID トークンの hd・確認済みのメール・メールのドメインがすべて一致したときだけ通す */
class AllowedDomainTests {

    static OidcUser user(String email, Object hd, boolean verified) {
        Map<String, Object> claims = new HashMap<>(Map.of("sub", "s", "email", email, "email_verified", verified));
        if (hd != null) claims.put("hd", hd);
        return new DefaultOidcUser(List.of(), new OidcIdToken("t", Instant.now(), Instant.now().plusSeconds(60), claims));
    }

    final AllowedDomain kmt = new AllowedDomain("kmt-neec.jp");

    @Test
    void allowsOnlyVerifiedWorkspaceAccountsOfTheDomain() {
        assertThat(kmt.allows(user("ai-tutor-test-student-001@kmt-neec.jp", "kmt-neec.jp", true))).isTrue();
        assertThat(kmt.allows(user("Teacher@KMT-NEEC.jp", "KMT-NEEC.jp", true))).isTrue();
        // 別の組織・個人の Gmail（hd なし）・未確認のメール・hd とメールの食い違いは拒否
        assertThat(kmt.allows(user("someone@g.neec.ac.jp", "g.neec.ac.jp", true))).isFalse();
        assertThat(kmt.allows(user("someone@gmail.com", null, true))).isFalse();
        assertThat(kmt.allows(user("x@kmt-neec.jp", "kmt-neec.jp", false))).isFalse();
        assertThat(kmt.allows(user("x@evil-kmt-neec.jp", "kmt-neec.jp", true))).isFalse();
        assertThat(kmt.allows(user("x@kmt-neec.jp", null, true))).isFalse();
    }

    @Test
    void emptyDomainAllowsEveryone() {
        assertThat(new AllowedDomain("").allows(user("someone@gmail.com", null, true))).isTrue();
    }
}
