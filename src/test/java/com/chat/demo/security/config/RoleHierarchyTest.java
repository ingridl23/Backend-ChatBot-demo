package com.chat.demo.security.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * El bean SecurityConfig.roleHierarchy (SUPER_ADMIN incluye ADMIN) tiene que aplicarse
 * tanto a las reglas de URL (p. ej. /api/users/me/**) como a @PreAuthorize.
 */
@SpringJUnitWebConfig(RoleHierarchyTest.TestConfig.class)
class RoleHierarchyTest {

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestConfig {

        @Bean
        static RoleHierarchy roleHierarchy() {
            return SecurityConfig.roleHierarchy();
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth
                            .requestMatchers("/url-admin").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                            .anyRequest().authenticated())
                    .build();
        }

        @Bean
        Endpoints endpoints() {
            return new Endpoints();
        }
    }

    @RestController
    static class Endpoints {
        @GetMapping("/url-admin")
        String urlAdmin() {
            return "ok";
        }

        @GetMapping("/method-admin")
        @PreAuthorize("hasRole('ADMIN')")
        String methodAdmin() {
            return "ok";
        }

        @GetMapping("/method-super-admin")
        @PreAuthorize("hasRole('SUPER_ADMIN')")
        String methodSuperAdmin() {
            return "ok";
        }
    }

    @Autowired
    WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void superAdminPassesAdminUrlRules() throws Exception {
        mvc.perform(get("/url-admin").with(user("sistemas").roles("SUPER_ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void superAdminPassesAdminMethodRules() throws Exception {
        mvc.perform(get("/method-admin").with(user("sistemas").roles("SUPER_ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void adminDoesNotGetSuperAdmin() throws Exception {
        mvc.perform(get("/method-super-admin").with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
    }

    @Test
    void otherRolesAreUnchanged() throws Exception {
        mvc.perform(get("/method-admin").with(user("user").roles("USER"))).andExpect(status().isForbidden());
    }
}
