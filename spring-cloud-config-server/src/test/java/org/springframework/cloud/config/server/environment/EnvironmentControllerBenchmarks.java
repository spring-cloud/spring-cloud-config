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

package org.springframework.cloud.config.server.environment;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import org.springframework.cloud.config.environment.Environment;
import org.springframework.cloud.config.environment.PropertySource;

/**
 * JMH micro benchmarks for the cost of one {@code /{name}-{profiles}.json} request in
 * {@link EnvironmentController}: flatten, nest and serialize, with no I/O. The repository
 * returns a prebuilt {@link Environment}.
 *
 * <p>
 * Two key shapes:
 * <ul>
 * <li>{@code flat}: keys with no dot or bracket that share prefixes, as in translation
 * catalogs ({@code catalog_item_abc}, {@code catalog_item_abcd}). 5.0.7 made this shape
 * about 76% more expensive per request (a {@code TreeSet} of every key).</li>
 * <li>{@code dotted}: Spring style keys, 15 levels deep, no key a prefix of another. This
 * is the shape the gh-2423 filter protects.</li>
 * </ul>
 *
 * <p>
 * Surefire does not run this class (its name does not end in {@code Tests}). To run it:
 *
 * <pre>
 * ./mvnw -pl spring-cloud-config-server -am test-compile
 * ./mvnw -pl spring-cloud-config-server dependency:build-classpath \
 *     -Dmdep.includeScope=test -Dmdep.outputFile=target/cp.txt
 * java -cp "spring-cloud-config-server/target/test-classes:spring-cloud-config-server/target/classes:$(cat spring-cloud-config-server/target/cp.txt)" \
 *     org.springframework.cloud.config.server.environment.EnvironmentControllerBenchmarks
 * </pre>
 *
 * Compare the score of a change against the score of its base commit, on the same
 * machine. Absolute numbers mean little across machines.
 *
 * @author Wen Castillo
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class EnvironmentControllerBenchmarks {

	private static final String[] SEGMENTS = { "server", "spring", "datasource", "cache", "client", "timeout", "url",
			"pool", "retry", "feature", "endpoint", "auth", "metrics", "tags", "limits" };

	/**
	 * Shape of the configuration property.
	 */
	@Param({ "flat", "dotted", "mixed" })
	public String shape;

	/**
	 * How many keys to use.
	 */
	@Param({ "2000", "20000" })
	public int keys;

	private EnvironmentController controller;

	@Setup
	public void setup() {
		Map<String, Object> map;
		switch (this.shape) {
			case "flat" -> map = flat(this.keys);
			case "dotted" -> map = dotted(this.keys);
			default -> {
				// translation catalog with a handful of Spring style keys, no collisions
				map = flat(this.keys - 20);
				Map<String, Object> d = dotted(20);
				map.putAll(d);
			}
		}
		Environment environment = new Environment("app", "default");
		environment.add(new PropertySource("bench", map));
		this.controller = new EnvironmentController((application, profile, label) -> environment);
	}

	@Benchmark
	public String jsonProperties() throws Exception {
		return this.controller.jsonProperties("app", "default", false).getBody();
	}

	static Map<String, Object> flat(int n) {
		Random random = new Random(42);
		Map<String, Object> map = new LinkedHashMap<>();
		while (map.size() < n) {
			StringBuilder key = new StringBuilder("catalog_item_");
			int length = 3 + random.nextInt(2);
			for (int i = 0; i < length; i++) {
				key.append((char) ('a' + random.nextInt(26)));
			}
			map.put(key.toString(), "value " + map.size());
		}
		return map;
	}

	static Map<String, Object> dotted(int n) {
		Random random = new Random(42);
		Map<String, Object> map = new LinkedHashMap<>();
		while (map.size() < n) {
			StringBuilder key = new StringBuilder("app");
			for (int i = 0; i < 15; i++) {
				key.append('.').append(SEGMENTS[random.nextInt(SEGMENTS.length)]).append(random.nextInt(30));
			}
			map.put(key.append(".value").toString(), "value " + map.size());
		}
		return map;
	}

	public static void main(String[] args) throws Exception {
		new Runner(new OptionsBuilder().include(EnvironmentControllerBenchmarks.class.getSimpleName()).build()).run();
	}

}
