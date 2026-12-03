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

import org.junit.jupiter.api.Test;

import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests {@link ConfigClientOAuth2BootstrapConfiguration} when Spring Boot's OAuth2 client
 * module is on the classpath (as it is for this module), in which case Boot's own binding
 * and mapping is used.
 */
class ConfigClientOAuth2WithBootClientTests {

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
		.withConfiguration(UserConfigurations.of(ConfigClientOAuth2BootstrapConfiguration.class))
		.withPropertyValues("spring.cloud.config.oauth2.enabled=true",
				"spring.cloud.config.oauth2.client-registration-id=config-server",
				"spring.security.oauth2.client.registration.config-server.client-id=client",
				"spring.security.oauth2.client.registration.config-server.client-secret=secret",
				"spring.security.oauth2.client.registration.config-server.authorization-grant-type=client_credentials",
				"spring.security.oauth2.client.provider.config-server.token-uri=http://localhost:9999/token",
				// Application login registration using a Boot provider shortcut
				"spring.security.oauth2.client.registration.github.client-id=app",
				"spring.security.oauth2.client.registration.github.client-secret=app-secret");

	@Test
	void usesBootBindingAndSupportsProviderShortcuts() {
		assertThat(ConfigClientOAuth2Support.BOOT_OAUTH2_CLIENT_IS_PRESENT).isTrue();
		this.contextRunner.run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context).doesNotHaveBean(ConfigClientOAuth2ClientProperties.class);
			ClientRegistrationRepository repository = context.getBean(ClientRegistrationRepository.class);
			assertThat(repository.findByRegistrationId("config-server")).isNotNull();
			assertThat(repository.findByRegistrationId("github")).isNotNull();
		});
	}

}
