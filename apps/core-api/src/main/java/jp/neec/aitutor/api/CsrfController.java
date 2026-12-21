package jp.neec.aitutor.api;

import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CSRF トークンを発行させるためのエンドポイント。
 * トークンは遅延生成なので、ここで読み出すことで XSRF-TOKEN Cookie をレスポンスに載せる。
 * フロントは Cookie が無いとき（初回・ログイン/ログアウト直後）にこれを呼ぶ。
 */
@RestController
public class CsrfController {

    @GetMapping("/api/csrf")
    public ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken();
        return ResponseEntity.noContent().build();
    }
}
