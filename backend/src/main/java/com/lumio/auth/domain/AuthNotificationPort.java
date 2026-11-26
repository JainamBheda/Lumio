package com.lumio.auth.domain;

/** Outbound port for delivering auth links. Implementations must not log raw tokens. */
public interface AuthNotificationPort {

	void sendEmailVerification(String email, String rawToken);

	void sendPasswordReset(String email, String rawToken);

}
