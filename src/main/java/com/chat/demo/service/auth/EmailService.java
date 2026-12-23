package com.chat.demo.service.auth;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

@Service
@RequiredArgsConstructor
public class EmailService {

	private static final Logger log = LoggerFactory.getLogger(EmailService.class);
	private final JavaMailSender mailSender;
	
	@Value("${spring.mail.username}")
	private String fromEmail;
	
	 /**
     * Manda el email de recuperación de contraseña con un link válido por tiempo limitado.
     * Si el envío falla se loguea el error pero NO se propaga la excepción al usuario:
     * la respuesta del endpoint siempre es 200 (para no revelar si el email existe).
     * Se manda en segundo plano: el envío tarda segundos, y esa demora delataría qué emails
     * están registrados (con uno inexistente se responde al instante).
     */
	
	public void  sendPasswordResetEmail(String toEmail, String userName, String resetLink) {
		CompletableFuture.runAsync(() -> send(toEmail, userName, resetLink));
	}
	
	private void send(String toEmail, String userName, String resetLink) {
		
		try {
			MimeMessage message = mailSender.createMimeMessage();
			MimeMessageHelper  helper = new MimeMessageHelper(message, true, "UTF-8");
			
			helper.setFrom(fromEmail);
			helper.setTo(toEmail);
			helper.setSubject("Recuperacion de contraseña");
			

            String htmlContent = """
                    <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto;">
                        <h2>Hola %s,</h2>
                        <p>Recibimos una solicitud para restablecer tu contraseña.</p>
                        <p>Hacé clic en el siguiente botón para crear una contraseña nueva:</p>
                        <div style="text-align: center; margin: 30px 0;">
                            <a href="%s"
                               style="background-color: #4CAF50; color: white; padding: 14px 28px;
                                      text-decoration: none; border-radius: 4px; font-size: 16px;">
                                Restablecer contraseña
                            </a>
                        </div>
                        <p>Si no solicitaste este cambio, podés ignorar este email.
                           Tu contraseña no será modificada.</p>
                        <p style="color: #888; font-size: 12px;">
                            Este enlace expira en 30 minutos.
                        </p>
                    </div>
                    """.formatted(userName, resetLink);

            
            
            helper.setText(htmlContent, true);
            mailSender.send(message);
            log.info("Password reset email sent to: {}", toEmail);

        } catch (MessagingException | MailException e) {
            // No propagamos: el endpoint siempre responde 200.
            log.error("Failed to send password reset email to {}: {}", toEmail, e.getMessage());
        }
		
	}
	
}
