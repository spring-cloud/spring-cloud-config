/*
 * Copyright 2013-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.cloud.config.client.oauth2;

import java.util.List;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.junit.jupiter.api.Test;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.util.ClassUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Tests for {@link ConfigClientOAuth2ClientProperties}. This module intentionally has
 * only {@code spring-security-oauth2-client} (not Spring Boot's OAuth2 client
 * auto-configuration) on the classpath, as that is what keeps Spring Boot from applying
 * its web security to an application that only uses OAuth2 for the config server call.
 */
class ConfigClientOAuth2ClientPropertiesTests {

	private final Log log = mock(Log.class);

	@Test
	void bootOAuth2ClientAutoConfigurationIsNotOnClasspath() {
		assertThat(ClassUtils
			.isPresent("org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientProperties", null))
			.isFalse();
		assertThat(
				ClassUtils.isPresent("org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration", null))
			.isFalse();
	}

	@Test
	void mapsClientCredentialsRegistrationWithTokenUri() {
		List<ClientRegistration> registrations = bind(Map.of(
				"spring.security.oauth2.client.registration.config-server.client-id", "client",
				"spring.security.oauth2.client.registration.config-server.client-secret", "secret",
				"spring.security.oauth2.client.registration.config-server.authorization-grant-type",
				"client_credentials", "spring.security.oauth2.client.registration.config-server.scope", "a,b",
				"spring.security.oauth2.client.provider.config-server.token-uri", "http://localhost:9999/token"))
			.asClientRegistrations(null, log);

		assertThat(registrations).singleElement().satisfies((registration) -> {
			assertThat(registration.getRegistrationId()).isEqualTo("config-server");
			assertThat(registration.getClientId()).isEqualTo("client");
			assertThat(registration.getClientSecret()).isEqualTo("secret");
			assertThat(registration.getAuthorizationGrantType()).isEqualTo(AuthorizationGrantType.CLIENT_CREDENTIALS);
			assertThat(registration.getScopes()).containsExactlyInAnyOrder("a", "b");
			assertThat(registration.getProviderDetails().getTokenUri()).isEqualTo("http://localhost:9999/token");
		});
	}

	@Test
	void explicitProviderIdIsHonored() {
		List<ClientRegistration> registrations = bind(Map.of("spring.security.oauth2.client.registration.cfg.provider",
				"idp", "spring.security.oauth2.client.registration.cfg.client-id", "client",
				"spring.security.oauth2.client.registration.cfg.authorization-grant-type", "client_credentials",
				"spring.security.oauth2.client.provider.idp.token-uri", "http://localhost:9999/token"))
			.asClientRegistrations(null, log);

		assertThat(registrations).singleElement()
			.satisfies((registration) -> assertThat(registration.getProviderDetails().getTokenUri())
				.isEqualTo("http://localhost:9999/token"));
	}

	@Test
	void failsWhenRequestedRegistrationHasNoProvider() {
		ConfigClientOAuth2ClientProperties properties = bind(
				Map.of("spring.security.oauth2.client.registration.cfg.client-id", "client"));

		assertThatIllegalStateException().isThrownBy(() -> properties.asClientRegistrations("cfg", log))
			.withMessageContaining("cfg");
	}

	@Test
	void unbuildableRegistrationsAreSkippedWhenNoRegistrationIdIsGiven() {
		ConfigClientOAuth2ClientProperties properties = bind(
				Map.of("spring.security.oauth2.client.registration.config-server.client-id", "client",
						"spring.security.oauth2.client.registration.config-server.authorization-grant-type",
						"client_credentials", "spring.security.oauth2.client.provider.config-server.token-uri",
						"http://localhost:9999/token",
						// No provider of its own, which this class cannot resolve
						"spring.security.oauth2.client.registration.github.client-id", "app"));

		assertThat(properties.asClientRegistrations(null, log)).singleElement()
			.satisfies((registration) -> assertThat(registration.getRegistrationId()).isEqualTo("config-server"));
		verify(this.log).warn(contains("'github'"));
	}

	@Test
	void onlyTheRequestedRegistrationIsBuilt() {
		ConfigClientOAuth2ClientProperties properties = bind(
				Map.of("spring.security.oauth2.client.registration.config-server.client-id", "client",
						"spring.security.oauth2.client.registration.config-server.authorization-grant-type",
						"client_credentials", "spring.security.oauth2.client.provider.config-server.token-uri",
						"http://localhost:9999/token",
						// An application login registration that relies on a Spring Boot
						// provider
						// shortcut and has no provider of its own here.
						"spring.security.oauth2.client.registration.github.client-id", "app"));

		assertThat(properties.asClientRegistrations("config-server", log)).singleElement()
			.satisfies((registration) -> assertThat(registration.getRegistrationId()).isEqualTo("config-server"));
	}

	@Test
	void failsWhenRequestedRegistrationIsMissing() {
		ConfigClientOAuth2ClientProperties properties = bind(
				Map.of("spring.security.oauth2.client.registration.other.client-id", "client"));

		assertThatIllegalStateException().isThrownBy(() -> properties.asClientRegistrations("config-server", log))
			.withMessageContaining("config-server");
	}

	private static ConfigClientOAuth2ClientProperties bind(Map<String, String> properties) {
		return new Binder(new MapConfigurationPropertySource(properties))
			.bind(ConfigClientOAuth2ClientProperties.PREFIX, Bindable.of(ConfigClientOAuth2ClientProperties.class))
			.get();
	}

}
