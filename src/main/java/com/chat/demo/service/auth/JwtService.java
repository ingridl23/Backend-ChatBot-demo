package com.chat.demo.service.auth;

import java.util.Date;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKey;
import io.jsonwebtoken.io.Decoders;
import com.chat.demo.exception.BadRequestException;
import io.jsonwebtoken.JwtException;
@Service
public class JwtService {

    // Marca del token temporal del login con 2FA: solo sirve para /api/auth/verify-2fa.
    private static final String TWO_FACTOR_PENDING = "2fa_pending";

    private final SecretKey SECRET;

    public JwtService(@Value("${JWT_SECRET}") String secret) {
        this.SECRET = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
    }

    public String generateToken(UserDetails userDetails) {
        return Jwts.builder()
                .subject(userDetails.getUsername())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 1000L * 60 * 60 * 8))
                .signWith(SECRET, Jwts.SIG.HS256)
                .compact();
    }

    public String extractUsername(String token) {
        return extractAllClaims(token).getSubject();
    }

    public boolean isTokenValid(String token, UserDetails userDetails) {
        Claims claims = extractAllClaims(token);
        // El token temporal del 2FA está firmado con la misma clave: sin este control serviría
        // como sesión y se podría entrar solo con la contraseña, sin el código.
        if (TWO_FACTOR_PENDING.equals(claims.get("type", String.class))) {
            return false;
        }
        String username = claims.getSubject();
        Date expiration = claims.getExpiration();
        return username.equals(userDetails.getUsername()) && expiration.after(new Date());
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(SECRET)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
    
    /*** Genera un token temporal de 5 minutos para el flujo 2FA **/
    
    public String generateTempToken(String username) {
    	return Jwts.builder()
    			.subject(username)
    			.claim("type", TWO_FACTOR_PENDING)
    			.issuedAt(new Date())
    			.expiration(new Date(System.currentTimeMillis()+5*60*1000)) // 5 minutos
    			.signWith(SECRET, Jwts.SIG.HS256)
    			.compact();
    }
    
    /***** Valida un token temporal 2FA y devuelve username. **/
    
    public String validateTempToken(String token) {
    	try {
    		Claims claims = Jwts.parser()
    				.verifyWith(SECRET)
    				.build()
    				.parseSignedClaims(token)
    				.getPayload();
    		
    		String type = claims.get("type", String.class);
    		if(!TWO_FACTOR_PENDING.equals(type)) {
    			throw new BadRequestException ("Invalid token type");
    			
    		}
    		
    		return claims.getSubject();
    	}catch (JwtException e) {
    		throw new BadRequestException("Invalid or expired temporary token");
    			
    	}
    }
    
}
