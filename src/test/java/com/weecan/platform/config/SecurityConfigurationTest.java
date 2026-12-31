package com.weecan.platform.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class SecurityConfigurationTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestWebConfiguration.class);
        context.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @AfterEach
    void tearDown() {
        if (context != null) context.close();
    }

    @Test
    void deniesUnauthenticatedAndAuthenticatedRequestsWhenIdentityIsDisabled() throws Exception {
        mockMvc.perform(get("/any-path")).andExpect(status().isForbidden());
        mockMvc.perform(get("/any-path").with(user("test-user"))).andExpect(status().isForbidden());
    }

    @Test
    void allowsAnonymousPublicWebsiteAndRobotsReads() throws Exception {
        mockMvc.perform(get("/api/v1/public/demo/pages")).andExpect(status().isOk());
        mockMvc.perform(get("/robots.txt")).andExpect(status().isOk());
    }

    @Test
    void allowsAnonymousCustomerRegistration() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")).andExpect(status().isOk());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import(SecurityConfiguration.class)
    static class TestWebConfiguration {
        @Bean
        ProbeController probeController() {
            return new ProbeController();
        }
    }

    @RestController
    static class ProbeController {
        @GetMapping("/any-path")
        String probe() {
            return "ok";
        }

        @GetMapping("/api/v1/public/demo/pages")
        String publicProbe() { return "[]"; }

        @GetMapping("/robots.txt")
        String robots() { return "User-agent: *"; }

        @PostMapping("/api/v1/auth/register")
        String registerProbe() { return "registered"; }
    }
}
