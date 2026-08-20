package com.xtrimtube.monolith;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SystemControllerTest {

    @Autowired
    private MockMvc mvc;

    /** The episode's claim, asserted: both contexts, one process. */
    @Test
    void reportsBothContextsFromOneProcess() throws Exception {
        mvc.perform(get("/api/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application").value("xtrimtube-monolith"))
                .andExpect(jsonPath("$.pid").isNumber())
                .andExpect(jsonPath("$.contexts.length()").value(2))
                .andExpect(jsonPath("$.contexts[0]").value("channels"))
                .andExpect(jsonPath("$.contexts[1]").value("videos"))
                .andExpect(jsonPath("$.database").value(org.hamcrest.Matchers.containsString("in-process")));
    }
}
