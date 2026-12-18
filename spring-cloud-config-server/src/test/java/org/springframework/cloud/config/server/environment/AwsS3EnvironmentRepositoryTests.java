/*
 * Copyright 2016-present the original author or authors.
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

package org.springframework.cloud.config.server.environment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketVersioningStatus;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutBucketVersioningRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.VersioningConfiguration;

import org.springframework.cloud.config.environment.Environment;
import org.springframework.cloud.config.environment.PropertySource;
import org.springframework.cloud.config.server.config.ConfigServerProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.testcontainers.containers.localstack.LocalStackContainer.Service.S3;

/**
 * @author Clay McCoy
 * @author Matej Nedić
 * @author Geonwook Ham
 */
@Testcontainers
@Tag("DockerRequired")
public class AwsS3EnvironmentRepositoryTests {

	@Container
	private static final LocalStackContainer localstack = new LocalStackContainer(
			DockerImageName.parse("localstack/localstack:4.0.3"))
		.withServices(S3);

	private final ConfigServerProperties server = new ConfigServerProperties();

	private final StaticCredentialsProvider staticCredentialsProvider = StaticCredentialsProvider
		.create(AwsBasicCredentials.create(localstack.getAccessKey(), localstack.getSecretKey()));

	private final S3Client s3Client = S3Client.builder()
		.region(Region.of(localstack.getRegion()))
		.credentialsProvider(staticCredentialsProvider)
		.endpointOverride(localstack.getEndpointOverride(S3))
		.build();

	private final EnvironmentRepository envRepo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server);

	private final EnvironmentRepository envRepoApplicationDir = new AwsS3EnvironmentRepository(s3Client, "bucket1",
			true, server);

	private final List<String> toBeRemoved = new ArrayList<>();

	final String yamlContent = "cloudfoundry:\n" + "  enabled: true\n" + "  accounts:\n" + "    - name: acc1\n"
			+ "      user: 'user1'\n" + "      password: 'password1'\n" + "      api: api.sys.acc1.cf-app.com\n"
			+ "      environment: test1\n" + "    - name: acc2\n" + "      user: 'user2'\n"
			+ "      password: 'password2'\n" + "      api: api.sys.acc2.cf-app.com\n" + "      environment: test2\n";

	final String jsonContent = "{\n" + " \"cloudfoundry\": {\n" + "  \"enabled\": true,\n" + "  \"accounts\": [{\n"
			+ "   \"name\": \"acc1\",\n" + "   \"user\": \"user1\",\n" + "   \"password\": \"password1\",\n"
			+ "   \"api\": \"api.sys.acc1.cf-app.com\",\n" + "   \"environment\": \"test1\"\n" + "  }, {\n"
			+ "   \"name\": \"acc2\",\n" + "   \"user\": \"user2\",\n" + "   \"password\": \"password2\",\n"
			+ "   \"api\": \"api.sys.acc2.cf-app.com\",\n" + "   \"environment\": \"test2\"\n" + "  }]\n" + " }\n"
			+ "}";

	final Properties expectedProperties = new Properties();

	{
		expectedProperties.put("cloudfoundry.enabled", true);
		expectedProperties.put("cloudfoundry.accounts[0].name", "acc1");
		expectedProperties.put("cloudfoundry.accounts[0].user", "user1");
		expectedProperties.put("cloudfoundry.accounts[0].password", "password1");
		expectedProperties.put("cloudfoundry.accounts[0].api", "api.sys.acc1.cf-app.com");
		expectedProperties.put("cloudfoundry.accounts[0].environment", "test1");
		expectedProperties.put("cloudfoundry.accounts[1].name", "acc2");
		expectedProperties.put("cloudfoundry.accounts[1].user", "user2");
		expectedProperties.put("cloudfoundry.accounts[1].password", "password2");
		expectedProperties.put("cloudfoundry.accounts[1].api", "api.sys.acc2.cf-app.com");
		expectedProperties.put("cloudfoundry.accounts[1].environment", "test2");
	}

	@BeforeAll
	public static void createBucket() {
		StaticCredentialsProvider staticCredentialsProvider = StaticCredentialsProvider
			.create(AwsBasicCredentials.create(localstack.getAccessKey(), localstack.getSecretKey()));
		S3Client s3Client = S3Client.builder()
			.region(Region.of(localstack.getRegion()))
			.credentialsProvider(staticCredentialsProvider)
			.endpointOverride(localstack.getEndpointOverride(S3))
			.build();
		s3Client.createBucket(CreateBucketRequest.builder().bucket("bucket1").build());
		s3Client.putBucketVersioning(PutBucketVersioningRequest.builder()
			.bucket("bucket1")
			.versioningConfiguration(VersioningConfiguration.builder().status(BucketVersioningStatus.ENABLED).build())
			.build());
	}

	@AfterEach
	public void cleanUp() {
		toBeRemoved.forEach(
				value -> s3Client.deleteObject(DeleteObjectRequest.builder().bucket("bucket1").key(value).build()));
		toBeRemoved.clear();
	}

	@Test
	public void multiDocumentYaml() throws IOException {
		Resource resource = new ClassPathResource("awss3/foo.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("foo.yaml", yamlString);
		resource = new ClassPathResource("awss3/foo-test1.yaml");
		yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("foo-test1.yaml", yamlString);
		resource = new ClassPathResource("awss3/application-test1.yaml");
		yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application-test1.yaml", yamlString);
		resource = new ClassPathResource("awss3/application.yaml");
		yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		final Environment env = envRepo.findOne("foo", "test1", null);
		assertThat(env.getPropertySources().size()).isEqualTo(5);
		List<PropertySource> propertySources = env.getPropertySources();
		// @formatter:off
		assertThat(propertySources.get(0).getName()).isEqualTo("s3:foo-test1"); // foo-test1.yaml
		assertThat(propertySources.get(0).getSource().get("app")).isEqualTo("test-test1-yaml");
		assertThat(propertySources.get(1).getName()).isEqualTo("s3:application-test1"); // application-test1.yaml
		assertThat(propertySources.get(1).getSource().get("app")).isEqualTo("test1-yaml");
		assertThat(propertySources.get(2).getName()).isEqualTo("s3:foo-test1"); // profile specific document in foo.yaml
		assertThat(propertySources.get(2).getSource().get("a")).isEqualTo(1);
		assertThat(propertySources.get(2).getSource().get("spring.config.activate.onProfile")).isEqualTo("test1");
		assertThat(propertySources.get(3).getName()).isEqualTo("s3:foo"); // non-profile specific document in foo.yaml
		assertThat(propertySources.get(3).getSource().get("a")).isEqualTo(0);
		assertThat(propertySources.get(4).getName()).isEqualTo("s3:application"); // application.yaml
		assertThat(propertySources.get(4).getSource().get("app")).isEqualTo("yaml");
		// @formatter:on
	}

	@Test
	public void negatedProfileDocumentIncludedWhenNoProfilesRequested() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		// null profiles → no active profiles → "!my-profile" should always match
		final Environment env = envRepo.findOne("application", null, null);

		List<PropertySource> propertySources = env.getPropertySources();
		Optional<PropertySource> negatedProfileSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"))
			.findFirst();
		assertThat(negatedProfileSource).as("negated profile document should be present when no profiles are active")
			.isPresent();
		assertThat(negatedProfileSource.get().getSource().get("demo.negatedProfileMarker"))
			.isEqualTo("present-when-my-profile-is-not-active");
	}

	@Test
	public void negatedProfileDocumentIncludedWhenProfileNotActive() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		final Environment env = envRepo.findOne("application", "default", null);

		List<PropertySource> propertySources = env.getPropertySources();
		Optional<PropertySource> negatedProfileSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"))
			.findFirst();
		assertThat(negatedProfileSource)
			.as("negated profile document should be present when 'my-profile' is not active")
			.isPresent();
		assertThat(negatedProfileSource.get().getSource().get("demo.negatedProfileMarker"))
			.isEqualTo("present-when-my-profile-is-not-active");

		Optional<PropertySource> baseSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.base"))
			.findFirst();
		assertThat(baseSource).as("non-profile-specific document should be present").isPresent();
		assertThat(baseSource.get().getSource().get("demo.base")).isEqualTo("base-value");
	}

	@Test
	public void negatedProfileDocumentDoesNotCollideWithSingleProfileDocument() {
		putFiles("test-service.yml", """
				spring.config.activate.on-profile: qa54-nspace23-docker
				fixture.document: qa54-nspace23
				---
				spring.config.activate.on-profile: "!qa56-nspace30-docker"
				fixture.negated: not-qa56-nspace30
				---
				fixture.unprofiled: always
				""");

		final Environment env = envRepo.findOne("test-service", "qa54-nspace23-docker", null);

		List<PropertySource> propertySources = env.getPropertySources();
		assertThat(propertySources.stream().anyMatch(ps -> ps.getSource().containsKey("fixture.document"))).isTrue();
		assertThat(propertySources.stream().anyMatch(ps -> ps.getSource().containsKey("fixture.negated"))).isTrue();
		assertThat(propertySources.stream().anyMatch(ps -> ps.getSource().containsKey("fixture.unprofiled"))).isTrue();
		assertThat(propertySources.stream().map(PropertySource::getName)).doesNotHaveDuplicates();
	}

	@Test
	public void negatedProfileDocumentExcludedWhenProfileIsActive() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		final Environment env = envRepo.findOne("application", "my-profile", null);

		List<PropertySource> propertySources = env.getPropertySources();
		boolean hasNegatedProfileMarker = propertySources.stream()
			.anyMatch(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"));
		assertThat(hasNegatedProfileMarker)
			.as("negated profile document should NOT be present when 'my-profile' is active")
			.isFalse();

		Optional<PropertySource> baseSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.base"))
			.findFirst();
		assertThat(baseSource).as("non-profile-specific document should still be present").isPresent();
		assertThat(baseSource.get().getSource().get("demo.base")).isEqualTo("base-value");
	}

	@Test
	public void negatedProfileDocumentExcludedWhenNegatedProfileIsOneOfMultipleActiveProfiles() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		// "my-profile" is among the active profiles, so "!my-profile" should not match
		final Environment env = envRepo.findOne("application", "my-profile,other-profile", null);

		List<PropertySource> propertySources = env.getPropertySources();
		boolean hasNegatedProfileMarker = propertySources.stream()
			.anyMatch(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"));
		assertThat(hasNegatedProfileMarker)
			.as("negated profile document should NOT be present when 'my-profile' is among the active profiles")
			.isFalse();
	}

	@Test
	public void negatedProfileDocumentIncludedWhenNegatedProfileIsAbsentFromMultipleActiveProfiles()
			throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		// neither "default" nor "other-profile" is "my-profile", so "!my-profile"
		// should match
		final Environment env = envRepo.findOne("application", "default,other-profile", null);

		List<PropertySource> propertySources = env.getPropertySources();
		Optional<PropertySource> negatedProfileSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"))
			.findFirst();
		assertThat(negatedProfileSource)
			.as("negated profile document should be present when 'my-profile' is absent from all active profiles")
			.isPresent();
		assertThat(negatedProfileSource.get().getSource().get("demo.negatedProfileMarker"))
			.isEqualTo("present-when-my-profile-is-not-active");
	}

	@Test
	public void twoNegatedProfileDocumentsBothIncludedWhenNeitherProfileIsActive() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-two-negated-profiles.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		final Environment env = envRepo.findOne("application", "default", null);

		List<PropertySource> propertySources = env.getPropertySources();

		// Both negated profile documents match, each in its own property source
		assertThat(propertySources)
			.as("negated profile documents should be present when neither 'my-profile' nor 'other-profile' is active")
			.anySatisfy(ps -> assertThat(ps.getSource().get("demo.negatedProfileMarker"))
				.isEqualTo("present-when-my-profile-is-not-active"))
			.anySatisfy(ps -> assertThat(ps.getSource().get("demo.otherNegatedMarker"))
				.isEqualTo("present-when-other-profile-is-not-active"));
		assertThat(propertySources).extracting(PropertySource::getName).doesNotHaveDuplicates();

		Optional<PropertySource> baseSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.base"))
			.findFirst();
		assertThat(baseSource).as("non-profile-specific document should be present").isPresent();
		assertThat(baseSource.get().getSource().get("demo.base")).isEqualTo("base-value");
	}

	@Test
	public void twoNegatedProfileDocumentsOnlyOneIncludedWhenOneProfileIsActive() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-two-negated-profiles.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		// "my-profile" is active, so the "!my-profile" document should be excluded
		// but the "!other-profile" document should still be included
		final Environment env = envRepo.findOne("application", "my-profile", null);

		List<PropertySource> propertySources = env.getPropertySources();

		boolean hasNegatedProfileMarker = propertySources.stream()
			.anyMatch(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"));
		assertThat(hasNegatedProfileMarker)
			.as("'!my-profile' document should NOT be present when 'my-profile' is active")
			.isFalse();

		Optional<PropertySource> otherNegatedSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.otherNegatedMarker"))
			.findFirst();
		assertThat(otherNegatedSource)
			.as("'!other-profile' document should still be present when 'my-profile' is active")
			.isPresent();
		assertThat(otherNegatedSource.get().getSource().get("demo.otherNegatedMarker"))
			.isEqualTo("present-when-other-profile-is-not-active");

		Optional<PropertySource> baseSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.base"))
			.findFirst();
		assertThat(baseSource).as("non-profile-specific document should still be present").isPresent();
		assertThat(baseSource.get().getSource().get("demo.base")).isEqualTo("base-value");
	}

	@Test
	public void complexProfileExpressionsAreEvaluatedCorrectly() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-complex-profile-expressions.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		// profile1 active, profile2 not active
		// "profile1 & !profile2" -> true
		// "!(profile1 & profile2)" -> !(true & false) -> true
		// "!profile1 | !profile2" -> false | true -> true
		Environment env = envRepo.findOne("application", "profile1", null);
		List<PropertySource> sources = env.getPropertySources();

		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.andExpression")))
			.as("'profile1 & !profile2' should match when profile1 active, profile2 not active")
			.isTrue();
		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.notAndExpression")))
			.as("'!(profile1 & profile2)' should match when not both profiles active")
			.isTrue();
		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.orNegatedExpression")))
			.as("'!profile1 | !profile2' should match when at least one profile is not active")
			.isTrue();
	}

	@Test
	public void complexProfileExpressionsAreExcludedWhenNotSatisfied() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-complex-profile-expressions.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		// both profile1 and profile2 active
		// "profile1 & !profile2" -> true & false -> false
		// "!(profile1 & profile2)" -> !(true & true) -> false
		// "!profile1 | !profile2" -> false | false -> false
		Environment env = envRepo.findOne("application", "profile1,profile2", null);
		List<PropertySource> sources = env.getPropertySources();

		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.andExpression")))
			.as("'profile1 & !profile2' should NOT match when both profiles are active")
			.isFalse();
		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.notAndExpression")))
			.as("'!(profile1 & profile2)' should NOT match when both profiles are active")
			.isFalse();
		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.orNegatedExpression")))
			.as("'!profile1 | !profile2' should NOT match when both profiles are active")
			.isFalse();
	}

	@Test
	public void orExpressionDocumentProducesNoEmptyOrDuplicateSources() throws IOException {
		// A file containing a single document matched by an OR profile expression must
		// not produce both an empty "s3:application" source and a
		// second, real one with the same name. the empty one can silently win on the
		// client since Spring's MutablePropertySources only keeps one source per name.
		Resource resource = new ClassPathResource("awss3/application-with-or-profile-expression.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application.yaml", yamlString);

		final Environment env = envRepo.findOne("application", "profile2", null);
		List<PropertySource> propertySources = env.getPropertySources();

		assertThat(propertySources).as("no empty property source should be added")
			.noneMatch(ps -> ps.getSource().isEmpty());

		List<String> names = propertySources.stream().map(PropertySource::getName).toList();
		assertThat(names).as("source names must be unique").doesNotHaveDuplicates();

		Optional<PropertySource> matched = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.datasource.driverClassName"))
			.findFirst();
		assertThat(matched).as("the OR-matched document should be present").isPresent();
		assertThat(matched.get().getSource().get("demo.datasource.driverClassName")).isEqualTo("org.postgresql.Driver");
	}

	@Test
	public void negatedProfileDocumentIncludedWhenProfileNotActive_ApplicationDirVariant() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application/application.yaml", yamlString);

		final Environment env = envRepoApplicationDir.findOne("application", "default", null);

		List<PropertySource> propertySources = env.getPropertySources();
		Optional<PropertySource> negatedProfileSource = propertySources.stream()
			.filter(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"))
			.findFirst();
		assertThat(negatedProfileSource)
			.as("negated profile document should be present when 'my-profile' is not active")
			.isPresent();
		assertThat(negatedProfileSource.get().getSource().get("demo.negatedProfileMarker"))
			.isEqualTo("present-when-my-profile-is-not-active");
	}

	@Test
	public void negatedProfileDocumentExcludedWhenNegatedProfileIsOneOfMultipleActiveProfiles_ApplicationDirVariant()
			throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-negated-profile.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application/application.yaml", yamlString);

		final Environment env = envRepoApplicationDir.findOne("application", "my-profile,other-profile", null);

		boolean hasNegatedProfileMarker = env.getPropertySources()
			.stream()
			.anyMatch(ps -> ps.getSource().containsKey("demo.negatedProfileMarker"));
		assertThat(hasNegatedProfileMarker)
			.as("negated profile document should NOT be present when 'my-profile' is among the active profiles")
			.isFalse();
	}

	@Test
	public void complexProfileExpressionsAreEvaluatedCorrectly_ApplicationDirVariant() throws IOException {
		Resource resource = new ClassPathResource("awss3/application-with-complex-profile-expressions.yaml");
		String yamlString = new String(Files.readAllBytes(Paths.get(resource.getURI())));
		putFiles("application/application.yaml", yamlString);

		Environment env = envRepoApplicationDir.findOne("application", "profile1", null);
		List<PropertySource> sources = env.getPropertySources();

		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.andExpression")))
			.as("'profile1 & !profile2' should match when profile1 active, profile2 not active")
			.isTrue();
		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.notAndExpression")))
			.as("'!(profile1 & profile2)' should match when not both profiles active")
			.isTrue();
		assertThat(sources.stream().anyMatch(ps -> ps.getSource().containsKey("demo.orNegatedExpression")))
			.as("'!profile1 | !profile2' should match when at least one profile is not active")
			.isTrue();
	}

	@Test
	public void failToFindNonexistentObject() {
		Environment env = envRepo.findOne("foo", "bar", null);
		assertThat(env.getPropertySources()).isEmpty();
	}

	@Test
	public void findPropertiesObject() {
		String propertyContent = "cloudfoundry.enabled=true\n" + "cloudfoundry.accounts[0].name=acc1\n"
				+ "cloudfoundry.accounts[0].user=user1\n" + "cloudfoundry.accounts[0].password=password1\n"
				+ "cloudfoundry.accounts[0].api=api.sys.acc1.cf-app.com\n"
				+ "cloudfoundry.accounts[0].environment=test1\n" + "cloudfoundry.accounts[1].name=acc2\n"
				+ "cloudfoundry.accounts[1].user=user2\n" + "cloudfoundry.accounts[1].password=password2\n"
				+ "cloudfoundry.accounts[1].api=api.sys.acc2.cf-app.com\n"
				+ "cloudfoundry.accounts[1].environment=test2\n";
		String versionId = putFiles("foo-bar.properties", propertyContent);

		// Pulling content from a .properties file forces a boolean into a String
		expectedProperties.put("cloudfoundry.enabled", "true");

		final Environment env = envRepo.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findJsonObject() {
		String versionId = putFiles("foo-bar.json", jsonContent);

		final Environment env = envRepo.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findYamlObject() {
		String versionId = putFiles("foo-bar.yaml", yamlContent);

		final Environment env = envRepo.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findYmlObject() {
		String versionId = putFiles("foo-bar.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findWithDefaultProfile() {
		String versionId = putFiles("foo.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", null, null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "default");
	}

	@Test
	public void findWithDefaultProfileUsingSuffix() {
		String versionId = putFiles("foo-default.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", null, null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "default");
	}

	@Test
	public void findWithMultipleProfilesAllFound() {
		// the version is the one of the last property source, here the one of the
		// first profile, which has the lowest precedence
		String versionId = putFiles("foo-profile1.yml", yamlContent);
		putFiles("foo-profile2.yml", jsonContent);

		final Environment env = envRepo.findOne("foo", "profile1,profile2", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 2, "profile1", "profile2");
	}

	@Test
	public void lastProfileTakesPrecedenceForProfileSpecificFiles() {
		putFiles("foo-profile1.properties", "greeting=profile1");
		putFiles("foo-profile2.properties", "greeting=profile2");

		final Environment env = envRepo.findOne("foo", "profile1,profile2", null);

		assertThat(env.getProfiles()).containsExactly("profile1", "profile2");
		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("profile2", "profile1");
	}

	@Test
	public void applicationSpecificFileTakesPrecedenceOverProfileDocumentOfSharedFile() {
		putFiles("foo.yml", "greeting: foo\n");
		putFiles("application.yml",
				"greeting: application\n---\nspring.config.activate.on-profile: profile1\ngreeting: shared\n");

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("foo", "shared", "application");
	}

	@Test
	public void laterDocumentTakesPrecedenceInAMultiDocumentFile() {
		putFiles("foo.yml", "greeting: first\n---\nspring.config.activate.on-profile: profile1\ngreeting: profile1\n"
				+ "---\ngreeting: last\n");

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("last", "profile1", "first");
		assertThat(env.getPropertySources()).extracting(PropertySource::getName).doesNotHaveDuplicates();
	}

	@Test
	public void documentOrderDecidesBetweenTheProfileDocumentsOfAFile() {
		putFiles("foo.yml", "greeting: default\n---\nspring.config.activate.on-profile: profile2\ngreeting: profile2\n"
				+ "---\nspring.config.activate.on-profile: profile1\ngreeting: profile1\n");

		assertThat(envRepo.findOne("foo", "profile1,profile2", null).getPropertySources())
			.extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("profile1", "profile2", "default");
		assertThat(envRepo.findOne("foo", "profile2,profile1", null).getPropertySources())
			.extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("profile1", "profile2", "default");
	}

	@Test
	public void negatedProfileDocumentFollowsTheDocumentOrder() {
		putFiles("foo.yml",
				"greeting: default\n---\nspring.config.activate.on-profile: \"!other\"\ngreeting: not-other\n");

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("not-other", "default");
	}

	@Test
	public void searchPathFileFollowsTheDocumentOrder() {
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server,
				List.of("{label}/{application}.yml"));
		putFiles("v1/app.yml", "greeting: first\n---\nspring.config.activate.on-profile: profile1\ngreeting: profile1\n"
				+ "---\ngreeting: last\n");

		Environment env = repo.findOne("app", "profile1", "v1");

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("last", "profile1", "first");
		assertThat(env.getPropertySources()).extracting(PropertySource::getName).doesNotHaveDuplicates();
	}

	@Test
	public void profileSpecificFileHonoursTheProfileExpressionsOfItsDocuments() {
		putFiles("foo-profile1.yml",
				"greeting: plain\n---\nspring.config.activate.on-profile: \"!other\"\ngreeting: not-other\n");

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("not-other", "plain");
		assertThat(env.getPropertySources()).extracting(PropertySource::getName).doesNotHaveDuplicates();
	}

	@Test
	public void invalidProfileExpressionSkipsOnlyItsDocument() {
		putFiles("foo.yml",
				"greeting: plain\n---\nspring.config.activate.on-profile: \"profile1 & (other\"\ngreeting: invalid\n");

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("plain");
	}

	@Test
	public void commaSeparatedProfilesActivateADocument() {
		putFiles("foo.yml",
				"greeting: plain\n---\nspring.config.activate.on-profile: other,profile1\ngreeting: listed\n");

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertThat(env.getPropertySources()).extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("listed", "plain");
	}

	@Test
	public void listOfProfilesActivatesADocumentOnlyForThoseProfiles() {
		putFiles("foo.yml", "greeting: plain\n---\nspring:\n  config:\n    activate:\n      on-profile:\n"
				+ "        - other\n        - profile1\ngreeting: listed\n");

		assertThat(envRepo.findOne("foo", "profile1", null).getPropertySources())
			.extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("listed", "plain");
		assertThat(envRepo.findOne("foo", "profile2", null).getPropertySources())
			.extracting(source -> (Object) source.getSource().get("greeting"))
			.containsExactly("plain");
	}

	@Test
	public void searchPathFileIsAddedOnceForSeveralProfilesWithOverrides() {
		ConfigServerProperties serverWithOverrides = new ConfigServerProperties();
		serverWithOverrides.setOverrides(Map.of("overridden", "yes"));
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false,
				serverWithOverrides, List.of("{label}/{application}.yml"));
		putFiles("v1/app.yml", "greeting: plain\n");

		Environment env = repo.findOne("app", "profile1,profile2", "v1");

		assertThat(env.getPropertySources()).hasSize(1);
		assertThat(env.getPropertySources().get(0).getSource().get("overridden")).isEqualTo("yes");
	}

	@Test
	public void findWithMultipleProfilesOneFound() {
		String versionId = putFiles("foo-profile2.yml", jsonContent);

		final Environment env = envRepo.findOne("foo", "profile1,profile2", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "profile1", "profile2");
	}

	@Test
	public void findWithOneProfileDefaultOneFound() {
		putFiles("foo-profile1.yml", jsonContent);
		String versionId = putFiles("foo.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", "profile1", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 2, "profile1");
	}

	@Test
	public void findWithNoProfileAndNoServerDefaultOneFound() {
		server.setDefaultProfile(null);
		String versionId = putFiles("foo.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", null, null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1);

	}

	@Test
	public void findWithLabel() {
		String versionId = putFiles("label1/foo-bar.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", "bar", "label1");

		assertExpectedEnvironment(env, "foo", "label1", versionId, 1, "bar");
	}

	@Test
	public void findWithVersion() {
		String versionId = putFiles("foo-bar.yml", yamlContent);

		final Environment env = envRepo.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findWithMultipleApplicationAllFound() {
		String versionId = putFiles("foo-profile1.yml", jsonContent);
		putFiles("bar-profile1.yml", jsonContent);

		final Environment env = envRepo.findOne("foo,bar", "profile1", null);
		assertThat(env.getPropertySources().get(0).getName()).isEqualTo("s3:bar-profile1");
		assertThat(env.getPropertySources().get(1).getName()).isEqualTo("s3:foo-profile1");

		assertExpectedEnvironment(env, "foo,bar", null, versionId, 2, "profile1");

	}

	@Test
	public void failToFindNonexistentObject_ApplicationDirVariant() {
		Environment env = envRepoApplicationDir.findOne("foo", "bar", null);
		assertThat(env.getPropertySources()).isEmpty();
	}

	@Test
	public void findPropertiesObject_ApplicationDirVariant() {
		String propertyContent = "cloudfoundry.enabled=true\n" + "cloudfoundry.accounts[0].name=acc1\n"
				+ "cloudfoundry.accounts[0].user=user1\n" + "cloudfoundry.accounts[0].password=password1\n"
				+ "cloudfoundry.accounts[0].api=api.sys.acc1.cf-app.com\n"
				+ "cloudfoundry.accounts[0].environment=test1\n" + "cloudfoundry.accounts[1].name=acc2\n"
				+ "cloudfoundry.accounts[1].user=user2\n" + "cloudfoundry.accounts[1].password=password2\n"
				+ "cloudfoundry.accounts[1].api=api.sys.acc2.cf-app.com\n"
				+ "cloudfoundry.accounts[1].environment=test2\n";
		String versionId = putFiles("foo/application-bar.properties", propertyContent);

		// Pulling content from a .properties file forces a boolean into a String
		expectedProperties.put("cloudfoundry.enabled", "true");

		final Environment env = envRepoApplicationDir.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findJsonObject_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-bar.json", jsonContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findYamlObject_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-bar.yaml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findYmlObject_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-bar.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findWithDefaultProfile_ApplicationDirVariant() {
		String versionId = putFiles("foo/application.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", null, null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "default");
	}

	@Test
	public void findWithDefaultProfileUsingSuffix_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-default.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", null, null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "default");
	}

	@Test
	public void findWithMultipleProfilesAllFound_ApplicationDirVariant() {
		// the version is the one of the last property source, here the one of the
		// first profile, which has the lowest precedence
		String versionId = putFiles("foo/application-profile1.yml", yamlContent);
		putFiles("foo/application-profile2.yml", jsonContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "profile1,profile2", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 2, "profile1", "profile2");
	}

	@Test
	public void findWithMultipleProfilesOneFound_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-profile2.yml", jsonContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "profile1,profile2", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "profile1", "profile2");
	}

	@Test
	public void findWithOneProfileDefaultOneFound_ApplicationDirVariant() {
		putFiles("foo/application-profile1.yml", jsonContent);
		String versionId = putFiles("foo/application.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "profile1", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 2, "profile1");
	}

	@Test
	public void findWithNoProfileAndNoServerDefaultOneFound_ApplicationDirVariant() {
		server.setDefaultProfile(null);
		String versionId = putFiles("foo/application.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", null, null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1);

	}

	@Test
	public void findWithLabel_ApplicationDirVariant() {
		String versionId = putFiles("label1/foo/application-bar.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "bar", "label1");

		assertExpectedEnvironment(env, "foo", "label1", versionId, 1, "bar");
	}

	@Test
	public void findWithVersion_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-bar.yml", yamlContent);

		final Environment env = envRepoApplicationDir.findOne("foo", "bar", null);

		assertExpectedEnvironment(env, "foo", null, versionId, 1, "bar");
	}

	@Test
	public void findWithMultipleApplicationAllFound_ApplicationDirVariant() {
		String versionId = putFiles("foo/application-profile1.yml", jsonContent);
		putFiles("bar/application-profile1.yml", jsonContent);

		final Environment env = envRepoApplicationDir.findOne("foo,bar", "profile1", null);
		assertThat(env.getPropertySources().get(0).getName()).isEqualTo("s3:bar/application-profile1");
		assertThat(env.getPropertySources().get(1).getName()).isEqualTo("s3:foo/application-profile1");

		assertExpectedEnvironment(env, "foo,bar", null, versionId, 2, "profile1");

	}

	@Test
	public void factoryCustomizable() {
		AwsS3EnvironmentRepositoryFactory factory = new AwsS3EnvironmentRepositoryFactory(new ConfigServerProperties());
		AwsS3EnvironmentProperties properties = new AwsS3EnvironmentProperties();
		properties.setRegion("us-east-1");
		properties.setEndpoint("https://myawsendpoint/");
		AwsS3EnvironmentRepository repository = factory.build(properties);
		assertThat(repository).isNotNull();
	}

	@Test
	public void getLocationsTest() {
		AwsS3EnvironmentRepositoryFactory factory = new AwsS3EnvironmentRepositoryFactory(new ConfigServerProperties());
		AwsS3EnvironmentProperties properties = new AwsS3EnvironmentProperties();
		properties.setRegion("us-east-1");
		properties.setBucket("test");
		AwsS3EnvironmentRepository repository = factory.build(properties);

		assertThat(repository.getLocations("app", "default", "main")).isEqualTo(
				new SearchPathLocator.Locations("app", "default", "main", null, new String[] { "s3://test/main" }));

		assertThat(repository.getLocations("app", "default", null))
			.isEqualTo(new SearchPathLocator.Locations("app", "default", null, null, new String[] { "s3://test/" }));

		assertThat(repository.getLocations("app", "default", ""))
			.isEqualTo(new SearchPathLocator.Locations("app", "default", "", null, new String[] { "s3://test/" }));

		ConfigServerProperties configServerProperties = new ConfigServerProperties();
		configServerProperties.setDefaultLabel("defaultlabel");
		factory = new AwsS3EnvironmentRepositoryFactory(configServerProperties);
		repository = factory.build(properties);

		assertThat(repository.getLocations("app", "default", null)).isEqualTo(new SearchPathLocator.Locations("app",
				"default", "defaultlabel", null, new String[] { "s3://test/defaultlabel" }));

		assertThat(repository.getLocations("app", "default", "")).isEqualTo(new SearchPathLocator.Locations("app",
				"default", "defaultlabel", null, new String[] { "s3://test/defaultlabel" }));
	}

	@Test
	public void searchPath_placeholderOnly_shouldResolveExactFile() {
		List<String> paths = List.of("{label}/{application}-{profile}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/foo-bar.yml", yamlContent);

		Environment env = repo.findOne("foo", "bar", "v1");
		assertThat(env.getPropertySources()).hasSize(1);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/foo-bar.yml");
	}

	@Test
	public void searchPath_wildcardOnly_shouldResolveAllProperties() {
		List<String> paths = List.of("{label}/common/*.properties");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/common/a.properties", "a=1\n");
		putFiles("v1/common/b.properties", "b=2\n");

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/common/a.properties");
		assertThat(env.getPropertySources().get(1).getName()).contains("v1/common/b.properties");
	}

	@Test
	public void searchPath_placeholderAndWildcard_shouldResolveMatchingKeys() {
		List<String> paths = List.of("{label}/{application}-{profile}.yml", "{label}/common/*.properties");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/foo-bar.yml", yamlContent);
		putFiles("v1/common/foo.properties", "k=v\n");

		Environment env = repo.findOne("foo", "bar", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/foo-bar.yml");
		assertThat(env.getPropertySources().get(1).getName()).contains("v1/common/foo.properties");
	}

	@Test
	public void searchPaths_orderMatters_forPropertySourceOrder() {
		List<String> paths = List.of("{label}/common/*.properties", "{label}/{application}-{profile}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/common/foo.properties", "k=v\n");
		putFiles("v1/foo-bar.yml", yamlContent);

		Environment env = repo.findOne("foo", "bar", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/common/foo.properties");
		assertThat(env.getPropertySources().get(1).getName()).contains("v1/foo-bar.yml");
	}

	@TestFactory
	public Stream<DynamicTest> searchPath_extensionPreserved() {
		List<String> exts = List.of("yml", "yaml", "properties", "json");
		return exts.stream().map(ext -> DynamicTest.dynamicTest(ext, () -> {
			List<String> paths = List.of("{label}/foo-bar." + ext);
			AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);

			String content = "key=v\n";
			if (ext.equals("yml") || ext.equals("yaml")) {
				content = yamlContent;
			}
			else if (ext.equals("json")) {
				content = jsonContent;
			}
			putFiles("v1/foo-bar." + ext, content);

			Environment env = repo.findOne("foo", "bar", "v1");
			assertThat(env.getPropertySources()).hasSize(1);
			assertThat(env.getPropertySources().get(0).getName()).contains("v1/foo-bar." + ext);
		}));
	}

	@Test
	public void searchPaths_applicationAsDirectory_shouldStillHonorSearchPaths() {
		List<String> paths = List.of("{label}/{application}/foo.*");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", true, server, paths);
		putFiles("v1/foo/foo.properties", "k=v\n");
		putFiles("v1/foo/foo.json", jsonContent);

		Environment env = repo.findOne("foo", "", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/foo/foo.properties");
		assertThat(env.getPropertySources().get(1).getName()).contains("v1/foo/foo.json");
	}

	@Test
	public void multiDocumentYaml_withSearchPaths_shouldKeepEveryDocumentUnderAUniqueName() throws IOException {
		List<String> paths = List.of("{label}/{application}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);

		String multi = "---\na: 1\n---\nb: 2\n";
		putFiles("lab/app.yml", multi);

		Environment env = repo.findOne("app", "", "lab");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources()).extracting(PropertySource::getName).doesNotHaveDuplicates();
		assertThat(env.getPropertySources().get(0).getSource().get("b")).isEqualTo(2);
		assertThat(env.getPropertySources().get(1).getSource().get("a")).isEqualTo(1);
	}

	@Test
	public void searchPaths_deduplication_shouldOnlyAddOnce() {
		List<String> paths = List.of("{label}/foo.yml", "{label}/{application}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/foo.yml", yamlContent);

		Environment env = repo.findOne("foo", "", "v1");
		assertThat(env.getPropertySources()).hasSize(1);
	}

	@Test
	public void searchPaths_literalStopsAtProperties() {
		List<String> paths = List.of("{label}/{application}");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/app.properties", "foo=bar\nflag=false\n");
		putFiles("v1/app.json", jsonContent);
		putFiles("v1/app.yml", yamlContent);

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(3);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/app.properties");
	}

	@Test
	public void searchPaths_literalStopsAtJson() {
		List<String> paths = List.of("{label}/{application}");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/app.json", jsonContent);
		putFiles("v1/app.yml", yamlContent);

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/app.json");
	}

	@Test
	public void searchPaths_literalStopsAtYaml() {
		List<String> paths = List.of("{label}/{application}");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/app.yml", yamlContent);

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(1);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/app.yml");
	}

	@Test
	public void searchPaths_dotWildcardAutoExtProperties() {
		List<String> paths = List.of("{label}/{application}.*");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/app.properties", "x=1\n");
		putFiles("v1/app.json", jsonContent);

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/app.properties");
	}

	@Test
	public void searchPaths_literalDirectoryScan() {
		List<String> paths = List.of("{label}/{application}");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/app/foo.properties", "a=1\n");
		putFiles("v1/app/sub/bar.yml", "bar: 2\n");

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/app/foo.properties");
		assertThat(env.getPropertySources().get(1).getName()).contains("v1/app/sub/bar.yml");
	}

	@Test
	public void searchPaths_doubleWildcardNested() {
		List<String> paths = List.of("{label}/**/*.properties");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("v1/foo/a.properties", "a=1\n");
		putFiles("v1/foo/sub/b.properties", "b=2\n");

		Environment env = repo.findOne("app", "", "v1");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("v1/foo/a.properties");
		assertThat(env.getPropertySources().get(1).getName()).contains("v1/foo/sub/b.properties");
	}

	@Test
	public void searchPaths_singleCharacterWildcard_shouldMatchExactlyOneChar() {
		List<String> paths = List.of("{label}/data-?.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("lab/data-a.yml", "a: 1\n");
		putFiles("lab/data-b.yml", "b: 2\n");
		putFiles("lab/data-10.yml", "x: 3\n"); // should not match

		Environment env = repo.findOne("app", "", "lab");
		assertThat(env.getPropertySources()).hasSize(2);
		assertThat(env.getPropertySources().get(0).getName()).contains("lab/data-a.yml");
		assertThat(env.getPropertySources().get(1).getName()).contains("lab/data-b.yml");
	}

	@Test
	public void searchPaths_wildcardAtStart_prefixExtractionEmpty_shouldMatchAll() {
		List<String> paths = List.of("{label}/*.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("lab/app.yml", yamlContent);
		putFiles("lab/other.yml", yamlContent);

		Environment env = repo.findOne("app", "", "lab");
		assertThat(env.getPropertySources()).hasSize(2);
	}

	@Test
	public void searchPaths_withEmptyLabel_shouldUseDefaultLabel() {
		ConfigServerProperties serverWithDefaultLabel = new ConfigServerProperties();
		serverWithDefaultLabel.setDefaultLabel("main");

		List<String> paths = List.of("{label}/foo-bar.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false,
				serverWithDefaultLabel, paths);

		putFiles("main/foo-bar.yml", yamlContent);

		Environment env = repo.findOne("foo", "", "");
		assertThat(env.getPropertySources()).hasSize(1);
		assertThat(env.getPropertySources().get(0).getName()).contains("main/foo-bar.yml");
	}

	@Test
	public void searchPaths_multipleLabels_shouldApplyForEachLabelInReverseOrder() {
		List<String> paths = List.of("{label}/{application}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);
		putFiles("lab1/app.yml", yamlContent);
		putFiles("lab2/app.yml", yamlContent);

		Environment env = repo.findOne("app", "", "lab1,lab2");
		assertThat(env.getPropertySources().get(0).getName()).contains("lab2/app.yml");
		assertThat(env.getPropertySources().get(1).getName()).contains("lab1/app.yml");
	}

	@Test
	public void searchPaths_negatedProfile_shouldIncludeDocumentWhenProfileNotActive() {
		List<String> paths = List.of("{label}/{application}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);

		String multiDocYaml = "spring:\n" + "  config:\n" + "    activate:\n" + "      on-profile: '!my-profile'\n"
				+ "negated: true\n" + "---\n" + "default-key: default-value\n";

		putFiles("v1/app.yml", multiDocYaml);

		Environment env = repo.findOne("app", "other-profile", "v1");

		assertThat(env.getPropertySources()).hasSize(2);
		boolean negatedPresent = env.getPropertySources()
			.stream()
			.anyMatch(ps -> Boolean.TRUE.equals(ps.getSource().get("negated")));
		assertThat(negatedPresent).isTrue();
	}

	@Test
	public void searchPaths_negatedProfile_shouldExcludeDocumentWhenProfileIsActive() {
		List<String> paths = List.of("{label}/{application}.yml");
		AwsS3EnvironmentRepository repo = new AwsS3EnvironmentRepository(s3Client, "bucket1", false, server, paths);

		String multiDocYaml = "spring:\n" + "  config:\n" + "    activate:\n" + "      on-profile: '!my-profile'\n"
				+ "negated: true\n" + "---\n" + "default-key: default-value\n";

		putFiles("v1/app.yml", multiDocYaml);

		Environment env = repo.findOne("app", "my-profile", "v1");

		assertThat(env.getPropertySources()).hasSize(1);
		boolean negatedPresent = env.getPropertySources()
			.stream()
			.anyMatch(ps -> Boolean.TRUE.equals(ps.getSource().get("negated")));
		assertThat(negatedPresent).isFalse();
	}

	private String putFiles(String fileName, String propertyContent) {
		toBeRemoved.add(fileName);
		return s3Client
			.putObject(PutObjectRequest.builder().bucket("bucket1").key(fileName).build(),
					RequestBody.fromString((propertyContent)))
			.versionId();
	}

	private void assertExpectedEnvironment(Environment env, String applicationName, String label, String versionId,
			int propertySourceCount, String... profiles) {
		assertThat(env.getName()).isEqualTo(applicationName);
		assertThat(env.getProfiles()).isEqualTo(profiles);
		assertThat(env.getLabel()).isEqualTo(label);
		assertThat(env.getVersion()).isEqualTo(versionId);
		assertThat(env.getPropertySources()).hasSize(propertySourceCount);
		for (PropertySource ps : env.getPropertySources()) {
			assertThat(ps.getSource()).isEqualTo(expectedProperties);
		}
	}

}
