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

package org.springframework.cloud.config.monitor;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.cloud.bus.BusProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sends real HTTP requests to an embedded server to verify the webhook validation filter
 * guards the monitor endpoint however its path is configured, including when the
 * DispatcherServlet is mapped under a custom servlet path.
 */
class WebhookValidationServletPathTests {

	private static final String SECRET = "secret";

	private static final String BODY = "{\"commits\":[{\"modified\":[\"application.yml\"]}]}";

	@Test
	void defaultPath() throws Exception {
		assertGuarded("/monitor");
	}

	@Test
	void customEndpointPath() throws Exception {
		assertGuarded("/hooks/monitor", "spring.cloud.config.server.monitor.endpoint.path=/hooks");
	}

	@Test
	void customServletPath() throws Exception {
		assertGuarded("/api/monitor", "spring.mvc.servlet.path=/api");
	}

	@Test
	void customServletPathAndEndpointPath() throws Exception {
		assertGuarded("/api/hooks/monitor", "spring.mvc.servlet.path=/api",
				"spring.cloud.config.server.monitor.endpoint.path=/hooks");
	}

	@Test
	void customServletPathAndDeprecatedEndpointPath() throws Exception {
		assertGuarded("/api/hooks/monitor", "spring.mvc.servlet.path=/api",
				"spring.cloud.config.monitor.endpoint.path=/hooks");
	}

	@Test
	void customContextPath() throws Exception {
		assertGuarded("/ctx/api/hooks/monitor", "server.servlet.context-path=/ctx", "spring.mvc.servlet.path=/api",
				"spring.cloud.config.server.monitor.endpoint.path=/hooks");
	}

	/**
	 * Asserts the endpoint is reachable at {@code path} with a valid signature (proving
	 * the path is right and not just a 404) and that an unsigned request is rejected.
	 */
	private static void assertGuarded(String path, String... properties) throws Exception {
		try (ConfigurableApplicationContext context = context(properties)) {
			int port = context.getEnvironment().getProperty("local.server.port", Integer.class);
			URI uri = URI.create("http://localhost:" + port + path);

			HttpResponse<String> signed = post(uri, true);
			assertThat(signed.statusCode()).as("signed request to %s", path).isEqualTo(200);

			HttpResponse<String> unsigned = post(uri, false);
			assertThat(unsigned.statusCode()).as("unsigned request to %s", path).isEqualTo(403);
		}
	}

	private static HttpResponse<String> post(URI uri, boolean signed) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri)
			.header("Content-Type", "application/json")
			.header("X-Github-Event", "push")
			.POST(BodyPublishers.ofString(BODY));
		if (signed) {
			request.header("X-Hub-Signature-256",
					"sha256=" + Sha256WebhookRequestValidator.sign(BODY.getBytes(StandardCharsets.UTF_8), SECRET));
		}
		return HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofString());
	}

	private static ConfigurableApplicationContext context(String... properties) {
		String[] all = new String[properties.length + 2];
		all[0] = "server.port=0";
		all[1] = "spring.cloud.config.server.monitor.github.webhook-secret=" + SECRET;
		System.arraycopy(properties, 0, all, 2, properties.length);
		return new SpringApplicationBuilder(BusConfig.class, EnvironmentMonitorAutoConfiguration.class,
				TomcatServletWebServerAutoConfiguration.class, ServerProperties.class,
				DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class,
				HttpMessageConvertersAutoConfiguration.class, JacksonAutoConfiguration.class,
				PropertyPlaceholderAutoConfiguration.class)
			.properties(all)
			.run();
	}

	@Configuration(proxyBeanMethods = false)
	static class BusConfig {

		@Bean
		public BusProperties busProperties() {
			return new BusProperties();
		}

	}

}
