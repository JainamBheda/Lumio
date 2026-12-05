package com.lumio.admin;
import static org.assertj.core.api.Assertions.assertThatThrownBy;import org.junit.jupiter.api.Test;import com.lumio.common.error.ApiException;import com.lumio.common.security.AdminAuthorizationService;
class AdminAuthorizationServiceTest{
	@Test void comparesConfiguredAdminEmailCaseInsensitivelyAndFailsClosed(){var auth=new AdminAuthorizationService("owner@example.com, ops@example.com",email->true);auth.requireAdmin("OWNER@example.com");assertThatThrownBy(()->auth.requireAdmin("candidate@example.com")).isInstanceOf(ApiException.class);assertThatThrownBy(()->new AdminAuthorizationService("",email->true).requireAdmin("owner@example.com")).isInstanceOf(ApiException.class);}
	@Test void refusesAnAllowlistedAddressNobodyHasProvenTheyOwn(){var auth=new AdminAuthorizationService("owner@example.com",email->false);assertThatThrownBy(()->auth.requireAdmin("owner@example.com")).isInstanceOf(ApiException.class);}
}
