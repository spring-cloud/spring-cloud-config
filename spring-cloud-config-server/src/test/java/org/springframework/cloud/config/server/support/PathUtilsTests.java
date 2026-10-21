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

package org.springframework.cloud.config.server.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

public class PathUtilsTests {

	@ParameterizedTest
	@ValueSource(strings = { "foo\nbar", "foo\rbar", "foo\tbar", "foo\u0000bar", "foo\u007Fbar", "foo\u0085bar",
			"foo\u2028bar", "foo\u2029bar", "\nfoo" })
	public void locationWithControlCharacterIsInvalid(String location) {
		assertThat(PathUtils.isInvalidEncodedLocation(location)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "foo%0Abar", "foo%0abar", "foo%0D%0Abar", "foo%09bar", "foo%00bar", "foo%7Fbar",
			"foo%C2%85bar", "foo%E2%80%A8bar" })
	public void locationWithEncodedControlCharacterIsInvalid(String location) {
		assertThat(PathUtils.isInvalidEncodedLocation(location)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "foo", "foo bar", "foo%20bar", "foo-bar_baz.1", "dev(_)spam", "föö" })
	public void validLocations(String location) {
		assertThat(PathUtils.isInvalidEncodedLocation(location)).isFalse();
	}

	@Test
	public void invalidProfilesWithControlCharacter() {
		assertThat(PathUtils.isInvalidProfiles("default\nINFO")).isTrue();
		assertThat(PathUtils.isInvalidProfiles("default%0AINFO")).isTrue();
	}

	@Test
	public void sanitizeForLogReplacesControlCharacters() {
		assertThat(PathUtils.sanitizeForLog("foo\nINFO forged\r\n\u2028line")).isEqualTo("foo_INFO forged___line");
	}

	@Test
	public void sanitizeForLogLeavesSafeValuesUnchanged() {
		String value = "foo bar%0A";
		assertThat(PathUtils.sanitizeForLog(value)).isSameAs(value);
		assertThat(PathUtils.sanitizeForLog(null)).isNull();
	}

}
