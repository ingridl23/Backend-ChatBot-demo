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
    private final JsonSecurityErrorHandler jsonSecurityErrorHandler;
    
    // Orígenes exactos (esquema + host + puerto, sin "/" final), separados por coma.
    // Se definen por perfil en application-*.properties; sin perfil, solo localhost.
    @Value("${app.cors.allowed-origins:http://localhost:4200,http://localhost:3000,http://localhost:5173}")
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
                		//evita el clásico bug de 403 en errores internos
                        // ASYNC: cuando termina un Flux/SSE (/api/chat/ask/stream) Spring MVC hace
                        // un async dispatch del mismo request, también sin JwtFilter. Ese request
                        // ya se autorizó al entrar; si se vuelve a autorizar llega anónimo, se
                        // rechaza con la respuesta ya enviada y Tomcat corta la conexión (el
                        // navegador ve net::ERR_INCOMPLETE_CHUNKED_ENCODING después del done).
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD, DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        // El logo/favicon/ícono del bot lo carga el navegador directo en <img>/<link>, sin JWT.
                        .requestMatchers(HttpMethod.GET, "/api/organizations/*/logo", "/api/organizations/*/favicon",
                                "/api/organizations/*/avatar").permitAll()
                        // SUPER_ADMIN implica ADMIN (roleHierarchy): donde dice ADMIN también entra Sistemas.
                        .requestMatchers("/api/users/me/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .requestMatchers("/api/users/area/**").hasAnyRole("ADMIN", "AREA_ADMIN")
                        // Alta de integrantes: ADMIN en su organización; AREA_ADMIN en su área y con
                        // rol USER (ver UserController).
                        .requestMatchers(HttpMethod.POST, "/api/users").hasAnyRole("ADMIN", "AREA_ADMIN")
                        // Habilitar/deshabilitar: AREA_ADMIN solo en su área (ver UserController).
                        .requestMatchers(HttpMethod.PATCH, "/api/users/*/enabled").hasAnyRole("SUPER_ADMIN", "AREA_ADMIN")
                        // Listado: ADMIN de la organización; editar/borrar solo SUPER_ADMIN
                        // (@PreAuthorize en UserController).
                        .requestMatchers("/api/users/**").hasRole("ADMIN")
                        // Lectura ADMIN; la escritura se restringe a SUPER_ADMIN con @PreAuthorize en
                        // RoleController/PermissionController.
                        .requestMatchers("/api/roles/**").hasRole("ADMIN")
                        .requestMatchers("/api/permissions/**").hasRole("ADMIN")
                        // Proveedores de LLM (API keys globales de la plataforma) y guardrails.
                        .requestMatchers("/api/llm-providers/**").hasRole("SUPER_ADMIN")
                        // Panel de Sistemas: estadísticas, exportaciones CSV y mantenimiento de la base.
                        .requestMatchers("/api/platform/**").hasRole("SUPER_ADMIN")
                        // Escritura de documentos solo SUPER_ADMIN (@PreAuthorize en DocumentController).
                        .requestMatchers("/api/documents/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .requestMatchers("/api/areas/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .requestMatchers("/api/chat/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .requestMatchers("/api/2fa/**").hasAnyRole("ADMIN", "USER", "AREA_ADMIN")
                        .anyRequest().authenticated()
                )
                // Sin esto, una request sin token (o con token inválido) recibe 403 en vez de 401.
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(jsonSecurityErrorHandler)
                        .accessDeniedHandler(jsonSecurityErrorHandler)
                )
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                // Después de JwtFilter: el límite del chat es por usuario autenticado.
                .addFilterAfter(rateLimitFilter, JwtFilter.class)
                .build();
    }

    // SUPER_ADMIN incluye todo lo de ADMIN: un usuario de Sistemas con solo SUPER_ADMIN puede
    // usar el chat, su perfil y lo que habilita ADMIN. Spring Security aplica este bean tanto a
    // las reglas de URL de arriba como a @PreAuthorize (hasRole/hasAnyRole). Los chequeos de rol
    // hechos en código no lo ven: usan CurrentUserProvider.isAdmin(...), que acepta SUPER_ADMIN.
    // Static: lo necesita la configuración de method security.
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
        config.setAllowedOrigins(normalizeOrigins(allowedOrigins));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        // Para que el front pueda leer cuánto esperar después de un 429 y la conversación que
        // creó /api/chat/ask/stream.
        config.setExposedHeaders(List.of("Retry-After", "X-Conversation-Id"));
        // El JWT viaja en el header Authorization, no en cookies: no hacen falta credenciales.
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    // El navegador manda el Origin sin "/" final, así que se quita para que coincida.
    // Los comodines se rechazan al arrancar: cualquiera puede crear un subdominio
    // en *.vercel.app o *.onrender.com.
    static List<String> normalizeOrigins(String[] origins) {
        List<String> result = java.util.Arrays.stream(origins)
                .map(String::trim)
                .filter(o -> !o.isEmpty())
                .map(o -> o.endsWith("/") ? o.substring(0, o.length() - 1) : o)
                .toList();
        for (String origin : result) {
            if (origin.contains("*")) {
                throw new IllegalStateException("Wildcard CORS origins are not allowed: " + origin);
            }
            if (!origin.startsWith("https://") && !origin.startsWith("http://")) {
                throw new IllegalStateException("CORS origin must include the scheme: " + origin);
            }
        }
        return result;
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
