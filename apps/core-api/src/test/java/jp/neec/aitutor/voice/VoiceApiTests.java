package jp.neec.aitutor.voice;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jp.neec.aitutor.persona.Personas;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class VoiceApiTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    SpeechSynthesizer synthesizer;

    private static String body(String text) {
        return "{\"text\":\"" + text + "\"}";
    }

    @Test
    void returnsWavForCleanedText() throws Exception {
        when(synthesizer.synthesize(anyString(), anyString())).thenReturn(new byte[] {1, 2, 3});
        mvc.perform(post("/api/voice/speech").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body("**大事**です [1]。")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("audio/wav"))
                .andExpect(content().bytes(new byte[] {1, 2, 3}));
        verify(synthesizer).synthesize(eq("大事です。"), eq(Personas.DEFAULT.voice()));
    }

    @Test
    void nothingToReadIs204AndDoesNotCallTts() throws Exception {
        mvc.perform(post("/api/voice/speech").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body("[1]")))
                .andExpect(status().isNoContent());
        verify(synthesizer, never()).synthesize(anyString(), anyString());
    }

    private static SpeechSynthesizer.Speech speech(byte[]... chunks) {
        var it = java.util.List.of(chunks).iterator();
        return new SpeechSynthesizer.Speech() {
            @Override
            public byte[] next() {
                return it.hasNext() ? it.next() : null;
            }

            @Override
            public void close() {
            }
        };
    }

    @Test
    void streamsChunksInOrder() throws Exception {
        when(synthesizer.open("大事です。", Personas.HINA.voice())).thenReturn(speech(new byte[] {1, 2}, new byte[] {3, 4}));
        var started = mvc.perform(post("/api/voice/speech/stream").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"大事です。\",\"persona\":\"hina\"}"))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andExpect(content().bytes(new byte[] {1, 2, 3, 4}));
    }

    @Test
    void streamFailureBeforeFirstSoundIs502AndNeedsLogin() throws Exception {
        when(synthesizer.open(anyString(), anyString())).thenThrow(new java.io.IOException("boom"));
        mvc.perform(post("/api/voice/speech/stream").with(oidcLogin()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body("こんにちは"))).andExpect(status().isBadGateway());
        mvc.perform(post("/api/voice/speech/stream").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body("こんにちは"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/voice/speech/stream").with(oidcLogin()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body("[1]"))).andExpect(status().isNoContent());
    }

    @Test
    void tooLongIs400() throws Exception {
        mvc.perform(post("/api/voice/speech").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body("あ".repeat(1001))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void requiresLoginAndCsrf() throws Exception {
        mvc.perform(post("/api/voice/speech").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body("こんにちは"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/voice/speech").with(oidcLogin())
                .contentType(MediaType.APPLICATION_JSON).content(body("こんにちは"))).andExpect(status().isForbidden());
    }

    @Test
    void ttsFailureIs502() throws Exception {
        when(synthesizer.synthesize(anyString(), anyString())).thenThrow(new RuntimeException("boom"));
        mvc.perform(post("/api/voice/speech").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body("こんにちは")))
                .andExpect(status().isBadGateway());
    }

    @Test
    void personaChoosesVoiceAndUnknownIs400() throws Exception {
        when(synthesizer.synthesize(anyString(), anyString())).thenReturn(new byte[] {1});
        mvc.perform(post("/api/voice/speech").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"こんにちは\",\"persona\":\"hina\"}"))
                .andExpect(status().isOk());
        verify(synthesizer).synthesize(eq("こんにちは"), eq(Personas.HINA.voice()));
        mvc.perform(post("/api/voice/speech").with(oidcLogin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"こんにちは\",\"persona\":\"nobody\"}"))
                .andExpect(status().isBadRequest());
    }
}
