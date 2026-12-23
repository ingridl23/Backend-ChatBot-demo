package com.chat.demo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

import com.sun.net.httpserver.HttpServer;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

/** Con API key se usa Resend; sin ella, SMTP. Un envío fallido nunca llega al usuario. */
class EmailServiceTest {

	private final JavaMailSender smtp = mock(JavaMailSender.class);
	private final AtomicReference<String> auth = new AtomicReference<>();
	private final AtomicReference<String> body = new AtomicReference<>();
	private int status = 200;
	private HttpServer resend;

	@BeforeEach
	void startResend() throws Exception {
		resend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		resend.createContext("/emails", exchange -> {
			auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			exchange.sendResponseHeaders(status, -1);
			exchange.close();
		});
		resend.start();
	}

	@AfterEach
	void stopResend() {
		resend.stop(0);
	}

	private EmailService service(String apiKey) {
		return new EmailService(smtp, "bot@x.com", apiKey, "Demo <demo@x.com>",
				"http://127.0.0.1:" + resend.getAddress().getPort() + "/emails");
	}

	@Test
	void usesResendWhenThereIsAnApiKey() {
		service("re_123").send("ana@x.com", "Recuperación", "<p>hola</p>");

		assertThat(auth.get()).isEqualTo("Bearer re_123");
		assertThat(body.get()).contains("\"from\":\"Demo <demo@x.com>\"", "\"to\":[\"ana@x.com\"]", "Recuperación");
		verifyNoInteractions(smtp);
	}

	@Test
	void usesSmtpWithoutApiKey() {
		when(smtp.createMimeMessage()).thenReturn(new MimeMessage((Session) null));

		service("").send("ana@x.com", "Recuperación", "<p>hola</p>");

		verify(smtp).send(any(MimeMessage.class));
		assertThat(body.get()).isNull();
	}

	@Test
	void aRejectedEmailDoesNotThrow() {
		status = 403;
		assertThatCode(() -> service("re_123").send("ana@x.com", "s", "h")).doesNotThrowAnyException();
	}
}
