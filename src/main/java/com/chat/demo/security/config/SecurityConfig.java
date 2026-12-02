package com.chat.demo.security.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;



@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final UserDetailsService userDetailsService;
    private final RateLimitFilter rateLimitFilter;
    
    @Value("${app.cors.allowed-origins:http://localhost:4200,http://localhost:3000}")
    private String[] allowedOrigins;
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(auth -> auth
                        // Los dispatch internos de error/forward no vuelven a pasar por JwtFilter
                        // (OncePerRequestFilter los saltea) y llegan anónimos: sin esto cualquier
                        // 404/405/500 se enmascara como 403 al reenviarse a /error.
                        // ASYNC: las respuestas Flux (p. ej. /api/chat/ask/stream) se escriben en un
                        // dispatch asíncrono que tampoco pasa por JwtFilter; solo ocurre para requests
                        // que ya pasaron la autorización en el dispatch REQUEST original.
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD, DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        // El logo/favicon lo carga el navegador directo en <img>/<link>, sin JWT.
                        .requestMatchers(HttpMethod.GET, "/api/organizations/*/logo", "/api/organizations/*/favicon").permitAll()
                        .requestMatchers("/api/users/me/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .requestMatchers("/api/users/area/**").hasAnyRole("ADMIN", "AREA_ADMIN")
                        // Alta y listado: ADMIN de la organización; editar/borrar solo SUPER_ADMIN
                        // (@PreAuthorize en UserController).
                        .requestMatchers("/api/users/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        // Lectura ADMIN/SUPER_ADMIN; la escritura se restringe a SUPER_ADMIN con
                        // @PreAuthorize en RoleController/PermissionController.
                        .requestMatchers("/api/roles/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers("/api/permissions/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        // Escritura de documentos solo SUPER_ADMIN (@PreAuthorize en DocumentController).
                        .requestMatchers("/api/documents/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN", "SUPER_ADMIN")
                        .requestMatchers("/api/areas/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN", "SUPER_ADMIN")
                        .requestMatchers("/api/chat/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .anyRequest().authenticated()
                )
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, JwtFilter.class)
                .build();
    }

    // SUPER_ADMIN incluye todo lo de ADMIN: un usuario de Sistemas con solo SUPER_ADMIN puede
    // usar el chat, su perfil y lo que habilita ADMIN. Spring Security aplica este bean tanto a
    // las reglas de URL de arriba como a @PreAuthorize (hasRole/hasAnyRole). Los chequeos de rol
    // que se hacen a mano en los controllers (isAdmin, hasRole(user, ...)) no lo ven y tratan a
    // SUPER_ADMIN explícitamente. Static: lo necesita la configuración de method security.
    @Bean
    static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.withDefaultRolePrefix()
                .role("SUPER_ADMIN").implies("ADMIN")
                .build();
    }

    // JwtFilter y RateLimitFilter son @Component: sin esto Spring Boot los registra además
    // como filtros del servlet, corren fuera de la cadena de seguridad y OncePerRequestFilter
    // los saltea dentro de ella (se pierde la autenticación -> 403).
    @Bean
    public FilterRegistrationBean<JwtFilter> jwtFilterRegistration(JwtFilter filter) {
        FilterRegistrationBean<JwtFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // Ajustar al dominio real del frontend en producción
        config.setAllowedOrigins(List.of(
                "http://localhost:4200",
                "http://localhost:3000",
                "http://localhost:5173",
                "https://*.vercel.app",
                "https://chat-bot-front-end-demo.onrender.com"
               
        ));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
