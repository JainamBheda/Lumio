package com.lumio.auth.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;

import com.lumio.auth.api.AuthResponses.CsrfResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Verifies the CSRF endpoint publishes the masked token expected by the request handler. */
class CsrfControllerTest {

	@Test
	void returnsTokenFromSecurityRequestAttribute() {
		CsrfTokenRepository repository = mock(CsrfTokenRepository.class);
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		CsrfToken masked = mock(CsrfToken.class);
		when(masked.getToken()).thenReturn("masked-csrf-value");
		when(request.getAttribute(CsrfToken.class.getName())).thenReturn(masked);

		CsrfResponse result = new CsrfController(repository).csrf(request, response);

		assertThat(result.token()).isEqualTo("masked-csrf-value");
		verifyNoInteractions(repository);
	}

}
