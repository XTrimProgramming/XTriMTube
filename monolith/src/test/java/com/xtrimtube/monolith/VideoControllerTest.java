package com.xtrimtube.monolith;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional} rolls each test back, so the video published below does not
 * change the row count the first test asserts. The seed data is committed at startup by
 * {@link DemoData}, outside these transactions, so it survives.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VideoControllerTest {

    @Autowired
    private MockMvc mvc;

    /**
     * The assertion that matters for the rest of the series: a video response carries its
     * channel's display name. Today one join provides it. Every episode after the split
     * has to keep this passing by other means.
     */
    @Test
    void listsVideosWithTheirChannel() throws Exception {
        mvc.perform(get("/api/videos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[0].title").isNotEmpty())
                .andExpect(jsonPath("$[0].channelHandle").isNotEmpty())
                .andExpect(jsonPath("$[0].channelDisplayName").isNotEmpty());
    }

    @Test
    void publishesAVideoToAnExistingChannel() throws Exception {
        var body =
                """
                {"title":"Bounded contexts, found not chosen",
                 "channelHandle":"@xtrimprogramming",
                 "durationSeconds":960}
                """;

        mvc.perform(post("/api/videos").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.views").value(0))
                .andExpect(jsonPath("$.channelDisplayName").value("XTrim Programming"));
    }

    /**
     * One transaction, one guarantee: an unknown channel means no video row is written.
     * Reproducing this across service boundaries is what sagas are for (episodes 20, 38).
     */
    @Test
    void refusesToPublishToAnUnknownChannel() throws Exception {
        var body = """
                {"title":"Orphan","channelHandle":"@nobody","durationSeconds":60}
                """;

        mvc.perform(post("/api/videos").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void returns404ForAnUnknownVideo() throws Exception {
        mvc.perform(get("/api/videos/999999")).andExpect(status().isNotFound());
    }
}
