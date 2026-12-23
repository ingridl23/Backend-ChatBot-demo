package com.chat.demo.security.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Límite de intentos por IP real en los endpoints públicos de acceso. */
class RateLimitFilterTest {

	private static RateLimitFilter filter(String header) {
		return new RateLimitFilter(new ObjectMapper(), 2, 20, header);
	}

	private static int post(RateLimitFilter filter, String path, String proxyIp, String clientIp) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
		request.setRemoteAddr(proxyIp);
		if (clientIp != null) {
			request.addHeader("CF-Connecting-IP", clientIp);
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, new MockFilterChain());
		return response.getStatus();
	}

	@Test
	void sameVisitorThroughDifferentProxiesIsLimited() throws Exception {
		RateLimitFilter filter = filter("CF-Connecting-IP");
		assertThat(post(filter, "/api/auth/verify-2fa", "10.0.0.1", "1.1.1.1")).isEqualTo(200);
		assertThat(post(filter, "/api/auth/verify-2fa", "10.0.0.2", "1.1.1.1")).isEqualTo(200);
		assertThat(post(filter, "/api/auth/verify-2fa", "10.0.0.3", "1.1.1.1")).isEqualTo(429);
		assertThat(post(filter, "/api/auth/verify-2fa", "10.0.0.3", "2.2.2.2")).isEqualTo(200);
		assertThat(post(filter, "/api/auth/login", "10.0.0.3", "1.1.1.1")).isEqualTo(200);
	}

	@Test
	void headerIsIgnoredWhenNotConfigured() throws Exception {
		RateLimitFilter filter = filter("");
		post(filter, "/api/auth/login", "9.9.9.9", "1.1.1.1");
		post(filter, "/api/auth/login", "9.9.9.9", "2.2.2.2");
		assertThat(post(filter, "/api/auth/login", "9.9.9.9", "3.3.3.3")).isEqualTo(429);
	}

	@Test
	void fallsBackToTheConnectionWithoutHeader() throws Exception {
		RateLimitFilter filter = filter("CF-Connecting-IP");
		post(filter, "/api/auth/login", "9.9.9.9", null);
		post(filter, "/api/auth/login", "9.9.9.9", null);
		assertThat(post(filter, "/api/auth/login", "9.9.9.9", null)).isEqualTo(429);
	}
}
