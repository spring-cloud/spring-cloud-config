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

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientProperties;
import org.springframework.cloud.config.client.oauth2.ConfigClientOAuth2Support.BootOAuth2ClientRegistrations;
import org.springframework.cloud.config.client.oauth2.ConfigClientOAuth2Support.OAuth2InterceptorRegistrar;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor.ClientRegistrationIdResolver;

/**
 * Bootstrap configuration for OAuth2 support in the legacy bootstrap flow.
 *
 * <p>
 * Spring Security's own auto-configuration does not run inside the Spring Cloud bootstrap
 * context, so {@link ConfigClientOAuth2ClientProperties} binding is done here explicitly
 * in order to build the default {@link ClientRegistrationRepository} from
 * {@code spring.security.oauth2.client.*}.
 * </p>
 *
 * <p>
 * Each layer of the chain is a {@link ConditionalOnMissingBean} so a user may override
 * any piece (the {@link ClientRegistrationRepository}, the
 * {@link OAuth2AuthorizedClientManager}, or the {@link #configClientOAuth2Interceptor}
 * bean itself) without rewriting the rest. A user may also supply a
 * {@link ClientRegistrationIdResolver} bean, in which case
 * {@code spring.cloud.config.oauth2.client-registration-id} is not required.
 * </p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({ OAuth2ClientHttpRequestInterceptor.class, ClientRegistrationRepository.class })
@ConditionalOnProperty(name = ConfigClientOAuth2Properties.PREFIX + ".enabled")
@EnableConfigurationProperties(ConfigClientOAuth2Properties.class)
public class ConfigClientOAuth2BootstrapConfiguration {

	/**
	 * Bean name of the OAuth2 {@link ClientHttpRequestInterceptor} consumed by the legacy
	 * bootstrap flow.
	 */
	public static final String OAUTH2_INTERCEPTOR_BEAN_NAME = "configClientOAuth2Interceptor";

	@Bean
	@ConditionalOnMissingBean
	public OAuth2AuthorizedClientManager configClientAuthorizedClientManager(
			ClientRegistrationRepository clientRegistrationRepository) {
		return OAuth2InterceptorRegistrar.buildAuthorizedClientManager(clientRegistrationRepository);
	}

	@Bean(name = OAUTH2_INTERCEPTOR_BEAN_NAME)
	@ConditionalOnMissingBean(name = OAUTH2_INTERCEPTOR_BEAN_NAME)
	public ClientHttpRequestInterceptor configClientOAuth2Interceptor(
			OAuth2AuthorizedClientManager authorizedClientManager, ConfigClientOAuth2Properties properties,
			ObjectProvider<ClientRegistrationIdResolver> clientRegistrationIdResolver) {
		// Resolved at creation time rather than via @ConditionalOnMissingBean, so a user
		// resolver wins regardless of bootstrap configuration order. The client
		// registration id is only required, and validated, when no resolver is supplied.
		ClientRegistrationIdResolver resolver = clientRegistrationIdResolver.getIfAvailable(() -> {
			String clientRegistrationId = OAuth2InterceptorRegistrar
				.requireClientRegistrationId(properties.getClientRegistrationId());
			return request -> clientRegistrationId;
		});
		return OAuth2InterceptorRegistrar.buildInterceptor(authorizedClientManager, resolver);
	}

	/**
	 * Builds the {@link ClientRegistrationRepository} with Spring Boot's own properties
	 * binding and mapping when it is on the classpath.
	 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnClass(name = ConfigClientOAuth2Support.BOOT_OAUTH2_CLIENT_PROPERTIES_CLASS)
	@EnableConfigurationProperties(OAuth2ClientProperties.class)
	static class BootClientRegistrationConfiguration {

		@Bean
		@ConditionalOnMissingBean
		ClientRegistrationRepository configClientClientRegistrationRepository(OAuth2ClientProperties properties) {
			return BootOAuth2ClientRegistrations.build(properties);
		}

	}

	/**
	 * Builds the {@link ClientRegistrationRepository} with the config client's own
	 * binding, which only needs Spring Security.
	 */
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnMissingClass(ConfigClientOAuth2Support.BOOT_OAUTH2_CLIENT_PROPERTIES_CLASS)
	static class DefaultClientRegistrationConfiguration {

		// A regular log is fine here: unlike the Config Data flow, the legacy bootstrap
		// context is created after logging has been initialized.
		private static final Log LOG = LogFactory.getLog(DefaultClientRegistrationConfiguration.class);

		// Bound with a Binder rather than @EnableConfigurationProperties so no
		// configuration metadata is generated for these properties, see
		// ConfigClientOAuth2ClientProperties.
		@Bean
		@ConditionalOnMissingBean
		ClientRegistrationRepository configClientClientRegistrationRepository(Environment environment,
				ConfigClientOAuth2Properties configClientProperties) {
			ConfigClientOAuth2ClientProperties properties = Binder.get(environment)
				.bind(ConfigClientOAuth2ClientProperties.PREFIX, Bindable.of(ConfigClientOAuth2ClientProperties.class))
				.orElseGet(ConfigClientOAuth2ClientProperties::new);
			return OAuth2InterceptorRegistrar.buildClientRegistrationRepository(properties,
					configClientProperties.getClientRegistrationId(), LOG);
		}

	}

}
