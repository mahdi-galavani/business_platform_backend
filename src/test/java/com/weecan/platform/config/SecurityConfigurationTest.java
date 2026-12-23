package com.weecan.platform.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@Import(SecurityConfiguration.class)
class SecurityConfigurationTest {
    @Autowired
    MockMvc mockMvc;

    @Test
    void deniesUnauthenticatedAndAuthenticatedRequests() throws Exception {
        mockMvc.perform(get("/any-path")).andExpect(status().isForbidden());
        mockMvc.perform(get("/any-path").with(user("test-user"))).andExpect(status().isForbidden());
    }
}
