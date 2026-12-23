package com.chat.demo.service.auth;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * Envío de mails. Por defecto usa SMTP (spring.mail.*); si hay app.mail.resend.api-key usa la API
 * HTTPS de Resend, para servidores que bloquean los puertos SMTP (plan gratis de Render).
 */
@Service
public class EmailService {

	private static final Logger log = LoggerFactory.getLogger(EmailService.class);
	private static final String RESET_SUBJECT = "Recuperación de contraseña";

	private final JavaMailSender mailSender;
	private final String smtpFrom;
	private final String resendApiKey;
	private final String resendFrom;
	private final String resendUrl;
	private final RestClient restClient;

	public EmailService(JavaMailSender mailSender,
			@Value("${spring.mail.username:}") String smtpFrom,
			@Value("${app.mail.resend.api-key:}") String resendApiKey,
			@Value("${app.mail.resend.from:}") String resendFrom,
			@Value("${app.mail.resend.url:https://api.resend.com/emails}") String resendUrl) {
		this.mailSender = mailSender;
		this.smtpFrom = smtpFrom;
		this.resendApiKey = resendApiKey.trim();
		this.resendFrom = resendFrom;
		this.resendUrl = resendUrl;
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(Duration.ofSeconds(5));
		requestFactory.setReadTimeout(Duration.ofSeconds(10));
		this.restClient = RestClient.builder().requestFactory(requestFactory).build();
	}

	/**
	 * Manda el email de recuperación de contraseña con un link válido por tiempo limitado.
	 * Si el envío falla se loguea el error pero NO se propaga la excepción al usuario:
	 * la respuesta del endpoint siempre es 200 (para no revelar si el email existe).
	 * Se manda en segundo plano: el envío tarda segundos, y esa demora delataría qué emails
	 * están registrados (con uno inexistente se responde al instante).
	 */
	public void sendPasswordResetEmail(String toEmail, String userName, String resetLink) {
		CompletableFuture.runAsync(() -> send(toEmail, RESET_SUBJECT, resetHtml(userName, resetLink)));
	}

	void send(String toEmail, String subject, String html) {
		boolean useResend = !resendApiKey.isEmpty();
		try {
			if (useResend) {
				sendWithResend(toEmail, subject, html);
			} else {
				sendWithSmtp(toEmail, subject, html);
			}
			log.info("Password reset email sent to: {} ({})", toEmail, useResend ? "Resend" : "SMTP");
		} catch (MessagingException | MailException | RestClientException e) {
			// El mensaje de Resend trae el motivo (p. ej. dominio sin verificar); nunca la API key.
			log.error("Failed to send password reset email to {}: {}", toEmail, e.getMessage());
		}
	}

	private void sendWithSmtp(String toEmail, String subject, String html) throws MessagingException {
		MimeMessage message = mailSender.createMimeMessage();
		MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
		helper.setFrom(smtpFrom);
		helper.setTo(toEmail);
		helper.setSubject(subject);
		helper.setText(html, true);
		mailSender.send(message);
	}

	private void sendWithResend(String toEmail, String subject, String html) {
		restClient.post()
				.uri(resendUrl)
				.headers(headers -> headers.setBearerAuth(resendApiKey))
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("from", resendFrom, "to", List.of(toEmail), "subject", subject, "html", html))
				.retrieve()
				.toBodilessEntity();
	}

	private static String resetHtml(String userName, String resetLink) {
		return """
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
				""".formatted(HtmlUtils.htmlEscape(userName, "UTF-8"), resetLink);
	}
}
