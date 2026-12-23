package com.chat.demo.service.auth;

import com.chat.demo.dto.TwoFactorSetupResponse;
import com.chat.demo.model.User;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.exception.BadRequestException;
import dev.samstevens.totp.code.*;
import dev.samstevens.totp.exceptions.QrGenerationException;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.qr.ZxingPngQrGenerator;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.time.SystemTimeProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;

import static dev.samstevens.totp.util.Utils.getDataUriForImage;

@Service
public class TwoFactorService {

   private static final Logger log = LoggerFactory.getLogger(TwoFactorService.class);
   // Nombre con el que la cuenta aparece en la app de autenticación.
   private final String issuer;

   private final UserRepository userRepository;
   private final DefaultSecretGenerator secretGenerator;
   private final CodeVerifier codeVerifier;

   public TwoFactorService(UserRepository userRepository,
           @Value("${app.two-factor.issuer:ChatBot}") String issuer) {
       this.issuer = issuer;
       this.userRepository = userRepository;
       this.secretGenerator = new DefaultSecretGenerator();
       this.codeVerifier = new DefaultCodeVerifier(
               new DefaultCodeGenerator(HashingAlgorithm.SHA1),
               new SystemTimeProvider()
       );
   }
   
   /**
    * Paso 1 de activación: genera un secreto TOTP y devuelve la URI
    * para que el frontend genere el QR code.
    * El secreto se guarda en el usuario pero 2FA NO se activa todavía
    * (se activa cuando el usuario confirma con un código válido).
    */
   
    @Transactional
    public TwoFactorSetupResponse generateSetup(User user) {
    	if (Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
    		throw new BadRequestException("Two-factor authentication is already enabled");
    		
    	}
    	
    	//Generar secreto de 32 caracteres Base32
    	String secret = secretGenerator.generate();
    	
    	//Guardar el secreto (aun no activado)
    	user.setTwoFactorSecret(secret);
    	user.setUpdatedAt(new Date());
    	userRepository.save(user);
    	
    	//Generar la URI otpauth:// para el qr
    	String qrCodeUri = getQrCodeUri(secret,user.getEmail());
    	
    	log.info("2FA setup initiated for user. {}", user.getUserName());
    	return new TwoFactorSetupResponse(secret, qrCodeUri);
    	
    }
   
    
    /**
     * Paso 2 de activación: el usuario escanea el QR y manda el código
     * de 6 dígitos. Si es válido, se activa 2FA.
     */
    
    @Transactional
    public void confirmSetup(User user, String code) {
    	if(Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
    		throw new BadRequestException("Two-factor authentication is already enabled");
    		
    	}
    	
    	String secret = user.getTwoFactorSecret();
    	if (secret == null || secret.isBlank()) {
    		  throw new BadRequestException("No 2FA setup in progress.Call setup first");
    		  
    		  
    	}
    	
    	if(!codeVerifier.isValidCode(secret, code)) {
    		  throw new BadRequestException("Invalid verification code");
        }
    	
    	user.setTwoFactorEnabled(true);
    	user.setUpdatedAt(new Date());
    	userRepository.save(user);
    	
    	log.info("2FA enabled for user: {}", user.getUserName());
    	
    	}
    

    /**
     * Desactiva 2FA. Requiere un código válido para confirmar que el
     * usuario tiene acceso a su app de autenticación.
     */
    @Transactional
    public void disable(User user, String code) {
    	if(!Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
    		throw new BadRequestException("Two-factor authentication is not enabled");
    		
    	}
    	
    	if(!codeVerifier.isValidCode(user.getTwoFactorSecret(), code)) {
    		  throw new BadRequestException("Invalid verification code");
    	}
    	
    	user.setTwoFactorEnabled(false);
    	user.setTwoFactorSecret(null);
    	user.setUpdatedAt(new Date());
    	userRepository.save(user);
    	
        log.info("2FA disabled for user: {}", user.getUserName());
    		
    }
   
    /**
     * Verifica un código TOTP contra el secreto del usuario.
     * Se usa durante el login cuando 2FA está activo.
     */
    
    public boolean verifyCode(User user,String code) {
    	if(user.getTwoFactorSecret() == null) {
    		return false;
    	}
    	
    	
    	return codeVerifier.isValidCode(user.getTwoFactorSecret(), code);
    }
   
   
   
    /**
     * Genera la URI otpauth:// que el frontend usa para mostrar el QR.
     * Formato: otpauth://totp/Issuer:email?secret=XXX&issuer=Issuer&algorithm=SHA1&digits=6&period=30
     */
    
    private String getQrCodeUri(String secret, String email) {
    	QrData data = new QrData.Builder()
    	.label(email)
    	.secret(secret)
    	.issuer(issuer)
    	.algorithm(HashingAlgorithm.SHA1)
    	.digits(6)
    	.period(30)
    	.build();
    	
    	return data.getUri();
        
        
    }
    
    
    
   
   
   
   
   
   
   
   
   
   
   
   
   
   
   
   
   
   
   
	
   
   
	
	
	
}
