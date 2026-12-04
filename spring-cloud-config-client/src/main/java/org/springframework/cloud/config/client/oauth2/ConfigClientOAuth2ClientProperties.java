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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.logging.Log;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

/**
 * Binds the standard {@code spring.security.oauth2.client.*} properties using only Spring
 * Security types, so the config client does not depend on Spring Boot's OAuth2 client
 * auto-configuration module (and therefore does not pull in Boot's web security
 * auto-configuration).
 *
 * <p>
 * The property names mirror those of Spring Boot's {@code OAuth2ClientProperties}, but
 * only the subset relevant to token acquisition is supported.
 * </p>
 *
 * <p>
 * This class is intentionally <em>not</em> annotated with
 * {@code @ConfigurationProperties}. The configuration processor would otherwise generate
 * property metadata for {@code spring.security.oauth2.client.registration} and
 * {@code provider} from this partial subset. When Spring Boot's OAuth2 client module is
 * also on the classpath, IDEs would then see two sources for those keys and flag valid
 * Boot properties (such as {@code user-info-uri}) as unknown. Instances are bound
 * explicitly with a {@code Binder} instead.
 * </p>
 */
public class ConfigClientOAuth2ClientProperties {

	/**
	 * Prefix of the standard Spring Security OAuth2 client properties.
	 */
	public static final String PREFIX = "spring.security.oauth2.client";

	/**
	 * OAuth2 client registrations, keyed by registration id.
	 */
	private final Map<String, Registration> registration = new LinkedHashMap<>();

	/**
	 * OAuth2 providers, keyed by provider id.
	 */
	private final Map<String, Provider> provider = new LinkedHashMap<>();

	public Map<String, Registration> getRegistration() {
		return this.registration;
	}

	public Map<String, Provider> getProvider() {
		return this.provider;
	}

	/**
	 * Builds the {@link ClientRegistration ClientRegistrations} for the configured
	 * registrations. When a registration id is given, only that registration is built and
	 * any problem with it fails fast. Other registrations (for example an application's
	 * own login registrations) are never built, so they cannot make the config client
	 * fail. When no registration id is given, every registration is built, but those that
	 * cannot be built (for example a registration that relies on one of Spring Boot's
	 * well-known provider shortcuts, which this class does not support) are skipped with
	 * a warning.
	 * @param registrationId the only registration to build, or {@code null} to build all
	 * of them
	 * @param log where to report skipped registrations. The config client runs before
	 * logging is initialized, so this must be a deferred log (see
	 * {@code DeferredLogFactory}) rather than one obtained from {@code LogFactory}
	 * @return the client registrations
	 */
	public List<ClientRegistration> asClientRegistrations(String registrationId, Log log) {
		List<ClientRegistration> registrations = new ArrayList<>();
		if (StringUtils.hasText(registrationId)) {
			Registration registration = this.registration.get(registrationId);
			Assert.state(registration != null,
					() -> "No client registration '" + registrationId + "' found under '" + PREFIX + ".registration'");
			registrations.add(asClientRegistration(registrationId, registration));
		}
		else {
			this.registration.forEach((id, registration) -> {
				try {
					registrations.add(asClientRegistration(id, registration));
				}
				catch (IllegalStateException | IllegalArgumentException ex) {
					log.warn("Skipping OAuth2 client registration '" + id + "' for the config client: "
							+ ex.getMessage());
				}
			});
		}
		return registrations;
	}

	private ClientRegistration asClientRegistration(String registrationId, Registration registration) {
		String providerId = StringUtils.hasText(registration.getProvider()) ? registration.getProvider()
				: registrationId;
		Provider provider = this.provider.get(providerId);
		Assert.state(provider != null, () -> "Provider ID must be specified for client registration '" + registrationId
				+ "' (no provider '" + providerId + "' is configured)");
		ClientRegistration.Builder builder = (StringUtils.hasText(provider.getIssuerUri()))
				? ClientRegistrations.fromIssuerLocation(provider.getIssuerUri()).registrationId(registrationId)
				: ClientRegistration.withRegistrationId(registrationId);
		if (StringUtils.hasText(provider.getAuthorizationUri())) {
			builder.authorizationUri(provider.getAuthorizationUri());
		}
		if (StringUtils.hasText(provider.getTokenUri())) {
			builder.tokenUri(provider.getTokenUri());
		}
		if (StringUtils.hasText(provider.getJwkSetUri())) {
			builder.jwkSetUri(provider.getJwkSetUri());
		}
		builder.clientId(registration.getClientId());
		if (registration.getClientSecret() != null) {
			builder.clientSecret(registration.getClientSecret());
		}
		if (StringUtils.hasText(registration.getClientAuthenticationMethod())) {
			builder.clientAuthenticationMethod(
					new ClientAuthenticationMethod(registration.getClientAuthenticationMethod()));
		}
		if (StringUtils.hasText(registration.getAuthorizationGrantType())) {
			builder.authorizationGrantType(new AuthorizationGrantType(registration.getAuthorizationGrantType()));
		}
		if (StringUtils.hasText(registration.getRedirectUri())) {
			builder.redirectUri(registration.getRedirectUri());
		}
		if (registration.getScope() != null && !registration.getScope().isEmpty()) {
			builder.scope(registration.getScope());
		}
		if (StringUtils.hasText(registration.getClientName())) {
			builder.clientName(registration.getClientName());
		}
		return builder.build();
	}

	/**
	 * A single client registration.
	 */
	public static class Registration {

		private String provider;

		private String clientId;

		private String clientSecret;

		private String clientAuthenticationMethod;

		private String authorizationGrantType;

		private String redirectUri;

		private Set<String> scope = new LinkedHashSet<>();

		private String clientName;

		public String getProvider() {
			return this.provider;
		}

		public void setProvider(String provider) {
			this.provider = provider;
		}

		public String getClientId() {
			return this.clientId;
		}

		public void setClientId(String clientId) {
			this.clientId = clientId;
		}

		public String getClientSecret() {
			return this.clientSecret;
		}

		public void setClientSecret(String clientSecret) {
			this.clientSecret = clientSecret;
		}

		public String getClientAuthenticationMethod() {
			return this.clientAuthenticationMethod;
		}

		public void setClientAuthenticationMethod(String clientAuthenticationMethod) {
			this.clientAuthenticationMethod = clientAuthenticationMethod;
		}

		public String getAuthorizationGrantType() {
			return this.authorizationGrantType;
		}

		public void setAuthorizationGrantType(String authorizationGrantType) {
			this.authorizationGrantType = authorizationGrantType;
		}

		public String getRedirectUri() {
			return this.redirectUri;
		}

		public void setRedirectUri(String redirectUri) {
			this.redirectUri = redirectUri;
		}

		public Set<String> getScope() {
			return this.scope;
		}

		public void setScope(Set<String> scope) {
			this.scope = scope;
		}

		public String getClientName() {
			return this.clientName;
		}

		public void setClientName(String clientName) {
			this.clientName = clientName;
		}

	}

	/**
	 * A single OAuth2 provider.
	 */
	public static class Provider {

		private String authorizationUri;

		private String tokenUri;

		private String jwkSetUri;

		private String issuerUri;

		public String getAuthorizationUri() {
			return this.authorizationUri;
		}

		public void setAuthorizationUri(String authorizationUri) {
			this.authorizationUri = authorizationUri;
		}

		public String getTokenUri() {
			return this.tokenUri;
		}

		public void setTokenUri(String tokenUri) {
			this.tokenUri = tokenUri;
		}

		public String getJwkSetUri() {
			return this.jwkSetUri;
		}

		public void setJwkSetUri(String jwkSetUri) {
			this.jwkSetUri = jwkSetUri;
		}

		public String getIssuerUri() {
			return this.issuerUri;
		}

		public void setIssuerUri(String issuerUri) {
			this.issuerUri = issuerUri;
		}

	}

}
