package com.chat.demo.security.config;

import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.chat.demo.service.auth.JwtService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
@Component
@RequiredArgsConstructor
public class JwtFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtFilter.class);

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

    	//antes estaba log.info pero se cambia para no generar login a nivel request y no generar volumen
    	//en produccion con trafico.
    	 log.debug("JwtFilter processing: {} {} | Auth header present: {}", 
    		        request.getMethod(), request.getRequestURI(), 
    		        request.getHeader("Authorization") != null);
    	
    	
        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            String token = authHeader.substring(7);
            String username = jwtService.extractUsername(token);

            if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                UserDetails userDetails = userDetailsService.loadUserByUsername(username);

                // Un usuario deshabilitado (o bloqueado) pierde el acceso de inmediato, aunque
                // su token todavía no haya expirado.
                if (!isActive(userDetails)) {
                    log.warn("Rejected token for inactive user: {}", userDetails.getUsername());
                } else if (jwtService.isTokenValid(token, userDetails)) {
                    UsernamePasswordAuthenticationToken authToken =
                            new UsernamePasswordAuthenticationToken(
                                    userDetails,
                                    null,
                                    userDetails.getAuthorities()
                            );
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                    //caso intermedio: se dispara solo cuando alguien se autentica correctamente, no en cada request.
                    //por eso lo dejamos igual. Si se necesita auditoria de sesiones se puede tomar desde aca.
                    log.info("Authenticated user: {} | authorities: {}", userDetails.getUsername(), userDetails.getAuthorities());
                }
            }
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Invalid JWT token: {}", e.getMessage());
        } catch (UsernameNotFoundException e) {
            // Token válido de un usuario que ya fue borrado: se trata como no autenticado (401).
            log.warn("JWT subject no longer exists: {}", e.getMessage());
        }
        
        log.debug("JwtFilter result: authenticated={}", 
        	    SecurityContextHolder.getContext().getAuthentication() != null);

        filterChain.doFilter(request, response);
    }

    private boolean isActive(UserDetails userDetails) {
        return userDetails.isEnabled()
                && userDetails.isAccountNonLocked()
                && userDetails.isAccountNonExpired()
                && userDetails.isCredentialsNonExpired();
    }
}
