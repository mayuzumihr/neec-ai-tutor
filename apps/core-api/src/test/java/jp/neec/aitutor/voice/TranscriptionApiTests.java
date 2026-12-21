package jp.neec.aitutor.voice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class TranscriptionApiTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    Transcriber transcriber;

    @Test
    void transcribesVoiceWithContext() throws Exception {
        when(transcriber.transcribe(any(), eq("audio/wav"), eq("問 1"))).thenReturn("git commit です");
        mvc.perform(multipart("/api/voice/transcription")
                        .file(new MockMultipartFile("audio", "a.wav", "audio/wav", WavAudioTests.tone(1, 0.3)))
                        .param("context", "問 1").with(oidcLogin()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("git commit です"))
                .andExpect(jsonPath("$.silent").value(false));
    }

    @Test
    void silenceIsNotSentToModel() throws Exception {
        mvc.perform(multipart("/api/voice/transcription")
                        .file(new MockMultipartFile("audio", "a.wav", "audio/wav", WavAudioTests.tone(1, 0)))
                        .with(oidcLogin()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value(""))
                .andExpect(jsonPath("$.silent").value(true));
        verify(transcriber, never()).transcribe(any(), anyString(), any());
    }

    @Test
    void rejectsOtherFormatsAndRequiresLogin() throws Exception {
        mvc.perform(multipart("/api/voice/transcription")
                        .file(new MockMultipartFile("audio", "a.webm", "audio/webm", new byte[100]))
                        .with(oidcLogin()).with(csrf()))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart("/api/voice/transcription")
                        .file(new MockMultipartFile("audio", "a.wav", "audio/wav", "RIFF....WAVEjunk".getBytes()))
                        .with(oidcLogin()).with(csrf()))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart("/api/voice/transcription")
                        .file(new MockMultipartFile("audio", "a.wav", "audio/wav", WavAudioTests.tone(1, 0.3)))
                        .with(csrf()))
                .andExpect(status().isUnauthorized());
    }
}
