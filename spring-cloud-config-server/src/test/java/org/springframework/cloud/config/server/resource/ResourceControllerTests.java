/*
 * Copyright 2015-present the original author or authors.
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

package org.springframework.cloud.config.server.resource;

import java.util.Map;

import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.cloud.config.server.encryption.ResourceEncryptor;
import org.springframework.cloud.config.server.environment.InvalidEnvironmentRequestException;
import org.springframework.cloud.config.server.environment.NativeEnvironmentProperties;
import org.springframework.cloud.config.server.environment.NativeEnvironmentRepository;
import org.springframework.cloud.config.server.environment.NativeEnvironmentRepositoryTests;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author Dave Syer
 *
 */
public class ResourceControllerTests {

	private ResourceController controller;

	private GenericResourceRepository repository;

	private ConfigurableApplicationContext context;

	private NativeEnvironmentRepository environmentRepository;

	@SuppressWarnings("unchecked")
	private Map<String, ResourceEncryptor> resourceEncryptorMap = Mockito.mock(Map.class);

	@AfterEach
	public void close() {
		if (this.context != null) {
			this.context.close();
		}
	}

	@BeforeEach
	public void init() {
		this.context = new SpringApplicationBuilder(NativeEnvironmentRepositoryTests.class).web(WebApplicationType.NONE)
			.run();
		this.environmentRepository = new NativeEnvironmentRepository(this.context.getEnvironment(),
				new NativeEnvironmentProperties(), ObservationRegistry.NOOP);
		this.repository = new GenericResourceRepository(this.environmentRepository);
		this.repository.setResourceLoader(this.context);
		this.controller = new ResourceController(this.repository, this.environmentRepository,
				this.resourceEncryptorMap);
		this.context.close();
	}

	@Test
	@Disabled // FIXME: configdata
	public void templateReplacement() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev", "template.json", true, "UTF-8");
		assertThat(replaceNewLines(resource)).matches("\\{\\s*\"foo\": \"dev_bar\"\\s*\\}")
			.as("Wrong content: " + resource);
	}

	@Test
	public void templateReplacementNotForResolvePlaceholdersFalse() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev", "template.json", false, "UTF-8");
		assertThat(replaceNewLines(resource)).matches("\\{\\s*\"foo\": \"\\$\\{foo\\}\"\\s*\\}")
			.as("Wrong content: " + resource);
	}

	@Test
	public void templateReplacementNotForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = new String(this.controller.binary("foo", "bar", "dev", "template.json"));
		assertThat(replaceNewLines(resource)).matches("\\{\\s*\"foo\": \"\\$\\{foo\\}\"\\s*\\}")
			.as("Wrong content: " + resource);
	}

	@Test
	public void escapedPlaceholder() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev", "placeholder.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: ${foo}");
	}

	@Test
	public void charsetWrongEncoding() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo_enc", "bar", "dev", "foo_enc", true, "ISO-8859-1");
		assertThat(resource).isEqualToIgnoringNewLines("foo: Ã¼Ã¤Ã¶");
	}

	@Test
	public void charsetRightEncoding() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo_enc", "bar", "dev", "foo_enc", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: üäö");
	}

	@Test
	public void applicationAndLabelPlaceholdersWithoutSlash() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}/{label}");
		String resource = this.controller.retrieve("dev", "bar", "spam", "foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationPlaceholderWithSlash() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}");
		String resource = this.controller.retrieve("dev(_)spam", "bar", "", "foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationPlaceholderWithSlashNullLabel() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}");
		String resource = this.controller.retrieve("dev(_)spam", "bar", null, "foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationPlaceholderStartsWithSlash() {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.retrieve("(_)dev", "bar", null, "foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void labelPlaceholderWithSlash() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		String resource = this.controller.retrieve("dev", "bar", "dev(_)spam", "foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void labelPlaceholderWithSlashAndDotDot() {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.retrieve("dev", "bar", "..(_)spam", "foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void labelPlaceholderStartsWithSlash() {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.retrieve("dev", "bar", "(_)spam", "foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void pathWithSlashAndDotDot() {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.retrieve("dev", "bar", "dev", "../foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void profilePlaceholderNullLabel() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{profile}");
		String resource = this.controller.retrieve("bar", "dev", null, "spam/foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void nullNameAndLabel() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		try {
			this.controller.retrieve(null, "foo", "bar", "spam/foo.txt", true, "UTF-8");
		}
		catch (Exception e) {
			assertThat(e).isNotNull();
		}
	}

	@Test
	public void labelWithSlash() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev(_)spam", "foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithoutFileExtension() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev", "foo", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar");
	}

	@Test
	public void resourceWithSlash() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev", "spam/foo.txt", true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithSlashRequest() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		MockHttpServletRequest request = new MockHttpServletRequest();
		ServletWebRequest webRequest = new ServletWebRequest(request, new MockHttpServletResponse());
		request.setRequestURI("/foo/bar/dev/" + "spam/foo.txt");
		String resource = this.controller.retrieve("foo", "bar", "dev", webRequest, true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithSlashRequestAndServletPath() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		MockHttpServletRequest request = new MockHttpServletRequest();
		ServletWebRequest webRequest = new ServletWebRequest(request, new MockHttpServletResponse());
		request.setServletPath("/spring");
		request.setRequestURI("/foo/bar/dev/" + "spam/foo.txt");
		String resource = this.controller.retrieve("foo", "bar", "dev", webRequest, true, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void labelWithSlashForResolvePlaceholdersFalse() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev(_)spam", "foo.txt", false, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithSlashForResolvePlaceholdersFalse() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		String resource = this.controller.retrieve("foo", "bar", "dev", "spam/foo.txt", false, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithSlashForResolvePlaceholdersFalseRequest() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		MockHttpServletRequest request = new MockHttpServletRequest();
		ServletWebRequest webRequest = new ServletWebRequest(request, new MockHttpServletResponse());
		request.setRequestURI("/foo/bar/dev/" + "spam/foo.txt");
		String resource = this.controller.retrieve("foo", "bar", "dev", webRequest, false, "UTF-8");
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationAndLabelPlaceholdersWithoutSlashForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}/{label}");
		byte[] resource = this.controller.binary("dev", "bar", "spam", "foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationPlaceholderWithSlashForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}");
		byte[] resource = this.controller.binary("dev(_)spam", "bar", "", "foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationPlaceholderWithSlashForBinaryNullLabel() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}");
		byte[] resource = this.controller.binary("dev(_)spam", "bar", null, "foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void applicationPlaceholderStartsWithSlashBinary() {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.binary("(_)spam", "bar", null, "foo.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void labelPlaceholderWithSlashForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		byte[] resource = this.controller.binary("dev", "bar", "dev(_)spam", "foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void labelPlaceholderWithSlashForBinaryAndDotDot() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.binary("dev", "bar", "..(_)spam", "foo.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void labelPlaceholderStartsWithSlashBinary() {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.binary("dev", "bar", "(_)spam", "foo.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void pathWithSlashAndDotDotForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{label}");
		assertThatThrownBy(() -> this.controller.binary("dev", "bar", "dev", "../foo.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class)
			.hasMessageContaining("Invalid request");
	}

	@Test
	public void profilePlaceholderForBinaryNullLabel() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{profile}");
		byte[] resource = this.controller.binary("bar", "dev", null, "spam/foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void forBinaryNullName() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		try {
			this.controller.binary(null, "foo", "bar", "spam/foo.txt");
		}
		catch (Exception e) {
			assertThat(e).isNotNull();
		}
	}

	@Test
	public void labelWithSlashForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		byte[] resource = this.controller.binary("foo", "bar", "dev(_)spam", "foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithSlashForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		byte[] resource = this.controller.binary("foo", "bar", "dev", "spam/foo.txt");
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void resourceWithSlashForBinaryRequest() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test");
		MockHttpServletRequest request = new MockHttpServletRequest();
		ServletWebRequest webRequest = new ServletWebRequest(request, new MockHttpServletResponse());
		request.setRequestURI("/foo/bar/dev/" + "spam/foo.txt");
		byte[] resource = this.controller.binary("foo", "bar", "dev", webRequest);
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	private String replaceNewLines(String text) {
		return text.replace("\r", "").replace("\n", "").replace("\t", "");
	}

	@Test
	public void nullLabelForBinary() throws Exception {
		this.environmentRepository.setSearchLocations("classpath:/test/{application}");
		MockHttpServletRequest request = new MockHttpServletRequest();
		ServletWebRequest webRequest = new ServletWebRequest(request, new MockHttpServletResponse());
		request.setRequestURI("/dev/spam/bar/" + "foo.txt");
		byte[] resource = this.controller.binary("dev/spam", "bar", null, webRequest);
		assertThat(new String(resource)).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void whenSupportedResourceWithDecrypt_thenSuccess() throws Exception {
		// given
		String decryptedStr = "{\"foo\": \"decrypted\"}";
		ResourceEncryptor resourceEncryptor = mock(ResourceEncryptor.class);
		when(resourceEncryptor.decrypt(anyString(), any())).thenReturn(decryptedStr);
		when(resourceEncryptorMap.get("json")).thenReturn(resourceEncryptor);

		this.environmentRepository.setSearchLocations("classpath:/test");
		this.controller.setEncryptEnabled(true);
		this.controller.setPlainTextEncryptEnabled(true);

		// when
		String resource = this.controller.retrieve("foo", "bar", "dev", "template.json", false, "UTF-8");

		// then
		assertThat(resource).isEqualTo(decryptedStr);
	}

	@Test
	public void whenUnknownResourceWithDecrypt_thenNothingChanged() throws Exception {
		// given
		String decryptedStr = "{\"foo\": \"decrypted\"}";
		ResourceEncryptor resourceEncryptor = mock(ResourceEncryptor.class);
		when(resourceEncryptor.decrypt(anyString(), any())).thenReturn(decryptedStr);
		when(resourceEncryptorMap.get("json")).thenReturn(resourceEncryptor);

		this.environmentRepository.setSearchLocations("classpath:/test");
		this.controller.setEncryptEnabled(true);
		this.controller.setPlainTextEncryptEnabled(true);

		// when
		String resource = this.controller.retrieve("foo", "bar", "dev", "spam/foo.txt", false, "UTF-8");

		// then
		assertThat(resource).isEqualToIgnoringNewLines("foo: dev_bar/spam");
	}

	@Test
	public void setSearchLocationsAppendSlashByConstructor() {
		final NativeEnvironmentProperties properties = new NativeEnvironmentProperties();
		properties.setSearchLocations(new String[] { "classpath:/test" });
		NativeEnvironmentRepository repo = new NativeEnvironmentRepository(this.context.getEnvironment(), properties,
				ObservationRegistry.NOOP);
		assertThat(repo.getSearchLocations()[0]).isEqualTo("classpath:/test/");
	}

	@Test
	public void controlCharacterTests() {
		assertThatThrownBy(() -> this.controller.retrieve("dev\nINFO", "bar", "label", "foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("dev%0AINFO", "bar", "label", "foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("dev", "bar", "label%0AINFO", "foo.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("dev", "bar", "label", "foo%0A.txt", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("dev\nINFO", "bar", "label", "foo.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("dev", "bar", "label%0D%0AINFO", "foo.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("dev", "bar", "label", "foo\n.txt"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
	}

	@Test
	public void invalidProfileTests() {
		assertThatThrownBy(
				() -> this.controller.retrieve("application", "bar,..,foo", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("application", "bar,..,foo", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("application", "..", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("application", "..", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(
				() -> this.controller.retrieve("application", "%2e%2e", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("application", "%2e%2e", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("application", "bar,%2e%2e,foo", "label", "template.json",
				true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("application", "bar,%2e%2e,foo", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(
				() -> this.controller.retrieve("application", "bar%2ffoo", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("application", "bar%2ffoo", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
	}

	@Test
	public void nameWithWildcard() {
		assertThatThrownBy(() -> this.controller.retrieve("foo*", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo**", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo?", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo*", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo**", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo?", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
	}

	@Test
	public void nameWithEncodedWildcard() {
		assertThatThrownBy(() -> this.controller.retrieve("foo%2A", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo%2a", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo%3F", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo%3f", "bar", "label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo%2A", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo%2a", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo%3F", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo%3f", "bar", "label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
	}

	@Test
	public void labelWithWildcard() {
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my*label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my**label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my?label", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my*label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my**label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my?label", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
	}

	@Test
	public void labelWithEncodedWildcard() {
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my%2Alabel", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my%2alabel", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my%3Flabel", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.retrieve("foo", "bar", "my%3flabel", "template.json", true, "UTF-8"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my%2Alabel", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my%2alabel", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my%3Flabel", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
		assertThatThrownBy(() -> this.controller.binary("foo", "bar", "my%3flabel", "template.json"))
			.isInstanceOf(InvalidEnvironmentRequestException.class);
	}

}
