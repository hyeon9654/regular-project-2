package external.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Real production filter chain; mock JWT decoding only. No DB, Redis or external API.
class MarketSecurityIntegrationTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;

    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    static class Fixture {
        @Bean JwtDecoder jwtDecoder() {
            JwtDecoder decoder = mock(JwtDecoder.class);
            for (String role : new String[]{"STAFF", "CUSTOMER"}) {
                when(decoder.decode(role)).thenReturn(Jwt.withTokenValue(role)
                        .header("alg", "RS256").subject("1").claim("role", role).build());
            }
            return decoder;
        }
        @Bean SecurityErrorHandler errors() { return new SecurityErrorHandler(JsonMapper.builder().build()); }
        @Bean Probe probe() { return new Probe(); }
    }

    @RestController
    static class Probe {
        @RequestMapping({"/api/staff/market/probe", "/internal/market/probe"})
        String reachable() { return "reachable"; }
    }

    @BeforeEach void start() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Fixture.class, SecurityConfig.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach void close() { if (context != null) context.close(); }

    @Test void staffRouteRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/staff/market/probe")).andExpect(status().isUnauthorized());
    }

    @Test void customerCannotEnterStaffMarket() throws Exception {
        mvc.perform(get("/api/staff/market/probe").header("Authorization", "Bearer CUSTOMER"))
                .andExpect(status().isForbidden());
    }

    @Test void staffCanReachControllerChecks() throws Exception {
        mvc.perform(get("/api/staff/market/probe").header("Authorization", "Bearer STAFF"))
                .andExpect(status().isOk());
    }

    @Test void internalMarketStaysClosedEvenForStaffWithCsrf() throws Exception {
        mvc.perform(get("/internal/market/probe").header("Authorization", "Bearer STAFF"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/internal/market/probe").cookie(new Cookie("accessToken", "STAFF")).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test void staffCookieWritesStillRequireCsrf() throws Exception {
        mvc.perform(post("/api/staff/market/probe").cookie(new Cookie("accessToken", "STAFF")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/staff/market/probe").header("Authorization", "Bearer STAFF"))
                .andExpect(status().isOk());
    }
}
