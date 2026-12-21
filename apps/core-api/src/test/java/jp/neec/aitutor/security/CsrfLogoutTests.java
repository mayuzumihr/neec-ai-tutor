package jp.neec.aitutor.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class CsrfLogoutTests {

    @Autowired
    MockMvc mvc;

    @Test
    void csrfEndpointIssuesXsrfCookieWithoutLogin() throws Exception {
        mvc.perform(get("/api/csrf"))
            .andExpect(status().isNoContent())
            .andExpect(cookie().exists("XSRF-TOKEN"))
            .andExpect(cookie().httpOnly("XSRF-TOKEN", false));
    }

    @Test
    void logoutWithoutCsrfTokenIsForbidden() throws Exception {
        mvc.perform(post("/logout").with(oidcLogin()))
            .andExpect(status().isForbidden());
    }

    @Test
    void logoutWithCookieTokenInHeaderReturns204() throws Exception {
        // ブラウザと同じ流れ: /api/csrf で Cookie を受け取り、その値をヘッダーに載せて POST
        MvcResult issued = mvc.perform(get("/api/csrf")).andReturn();
        Cookie xsrf = issued.getResponse().getCookie("XSRF-TOKEN");

        mvc.perform(post("/logout").with(oidcLogin())
                .cookie(xsrf)
                .header("X-XSRF-TOKEN", xsrf.getValue()))
            .andExpect(status().isNoContent());
    }

    @Test
    void logoutWithMockCsrfReturns204() throws Exception {
        mvc.perform(post("/logout").with(oidcLogin()).with(csrf()))
            .andExpect(status().isNoContent());
    }

    @Test
    void loginAlwaysAsksGoogleToChooseAccount() throws Exception {
        String location = mvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getHeader("Location");
        org.assertj.core.api.Assertions.assertThat(location)
                .startsWith("https://accounts.google.com/").contains("prompt=select_account")
                // 利用ドメインのアカウントだけを選択画面に出す
                .contains("hd=kmt-neec.jp");
    }

    @Test
    void apiWithoutLoginIs401() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }
}
