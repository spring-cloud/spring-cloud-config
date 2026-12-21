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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeSet;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.yaml.snakeyaml.DumperOptions.FlowStyle;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.Tag;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.cloud.config.environment.Environment;
import org.springframework.cloud.config.environment.EnvironmentMediaType;
import org.springframework.cloud.config.environment.PropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.PlaceholderResolutionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.cloud.config.server.support.EnvironmentPropertySource.prepareEnvironment;
import static org.springframework.cloud.config.server.support.EnvironmentPropertySource.resolveMapPlaceholders;
import static org.springframework.cloud.config.server.support.EnvironmentPropertySource.resolvePlaceholders;
import static org.springframework.cloud.config.server.support.PathUtils.isInvalidEncodedLocation;
import static org.springframework.cloud.config.server.support.PathUtils.isInvalidProfiles;
import static org.springframework.cloud.config.server.support.PathUtils.sanitizeForLog;

/**
 * @author Dave Syer
 * @author Spencer Gibb
 * @author Roy Clarkson
 * @author Bartosz Wojtkiewicz
 * @author Rafal Zukowski
 * @author Ivan Corrales Solera
 * @author Daniel Frey
 * @author Ian Bondoc
 * @author Chen Li
 *
 */
@RestController
@RequestMapping(method = RequestMethod.GET, path = "${spring.cloud.config.server.prefix:}")
public class EnvironmentController {

	private static final Log LOG = LogFactory.getLog(EnvironmentController.class);

	/**
	 * When fewer than one key in this many has a dot or a bracket, {@code hasDottedKeys}
	 * probes the prefixes of those keys instead of sorting all the keys.
	 */
	private static final int SPARSE_DELIMITED_KEYS_RATIO = 8;

	private EnvironmentRepository repository;

	private JsonMapper objectMapper;

	private boolean stripDocument = true;

	private boolean acceptEmpty = true;

	private boolean validateProfiles = true;

	private boolean ignoreUnresolvableNestedPlaceholders = false;

	public EnvironmentController(EnvironmentRepository repository) {
		this(repository, new JsonMapper());
	}

	public EnvironmentController(EnvironmentRepository repository, JsonMapper objectMapper) {
		this.repository = repository;
		this.objectMapper = objectMapper;
	}

	/**
	 * Flag to indicate that YAML documents which are not a map should be stripped of the
	 * "document" prefix that is added by Spring (to facilitate conversion to Properties).
	 * @param stripDocument the flag to set
	 */
	public void setStripDocumentFromYaml(boolean stripDocument) {
		this.stripDocument = stripDocument;
	}

	/**
	 * Flag to indicate that If HTTP 404 needs to be sent if Application is not Found.
	 * @param acceptEmpty the flag to set
	 */
	public void setAcceptEmpty(boolean acceptEmpty) {
		this.acceptEmpty = acceptEmpty;
	}

	/**
	 * Flag to indicate that spring profiles are to be validated (default true). If set to
	 * false, then profiles with invalid characters (e.g. '-') will throw an exception.
	 * @param validateProfiles the flag to set
	 */
	public void setValidateProfiles(boolean validateProfiles) {
		this.validateProfiles = validateProfiles;
	}

	/**
	 * Flag indicating that unresolvable nested placeholders should be ignored when
	 * resolving placeholders in YAML and JSON responses.
	 * @param ignoreUnresolvableNestedPlaceholders the flag to set
	 */
	public void setIgnoreUnresolvableNestedPlaceholders(boolean ignoreUnresolvableNestedPlaceholders) {
		this.ignoreUnresolvableNestedPlaceholders = ignoreUnresolvableNestedPlaceholders;
	}

	@GetMapping(path = "/{name}/{profiles:(?!.*\\b\\.(?:ya?ml|properties|json)\\b).*}",
			produces = MediaType.APPLICATION_JSON_VALUE)
	public Environment defaultLabel(@PathVariable String name, @PathVariable String profiles) {
		return getEnvironment(name, profiles, null, false);
	}

	@GetMapping(path = "/{name}/{profiles:(?!.*\\b\\.(?:ya?ml|properties|json)\\b).*}",
			produces = EnvironmentMediaType.V2_JSON)
	public Environment defaultLabelIncludeOrigin(@PathVariable String name, @PathVariable String profiles) {
		return getEnvironment(name, profiles, null, true);
	}

	@GetMapping(path = "/{name}/{profiles}/{label:.*}", produces = MediaType.APPLICATION_JSON_VALUE)
	public Environment labelled(@PathVariable String name, @PathVariable String profiles, @PathVariable String label) {
		return getEnvironment(name, profiles, label, false);
	}

	@GetMapping(path = "/{name}/{profiles}/{label:.*}", produces = EnvironmentMediaType.V2_JSON)
	public Environment labelledIncludeOrigin(@PathVariable String name, @PathVariable String profiles,
			@PathVariable String label) {
		return getEnvironment(name, profiles, label, true);
	}

	public Environment getEnvironment(String name, String profiles, String label, boolean includeOrigin) {
		try {
			name = normalize(name);
			label = normalize(label);
			if (this.validateProfiles && isInvalidProfiles(profiles)) {
				throw new InvalidEnvironmentRequestException("Invalid request");
			}
			Environment environment = this.repository.findOne(name, profiles, label, includeOrigin);
			if (!this.acceptEmpty && (environment == null || environment.getPropertySources().isEmpty())) {
				throw new EnvironmentNotFoundException("Profile Not found");
			}
			return environment;
		}
		catch (Exception e) {
			LOG.warn(String.format("Error getting the Environment with name=%s profiles=%s label=%s includeOrigin=%b",
					sanitizeForLog(name), sanitizeForLog(profiles), sanitizeForLog(label), includeOrigin), e);
			throw e;
		}
	}

	private String normalize(String part) {
		if (isInvalidEncodedLocation(part)) {
			throw new InvalidEnvironmentRequestException("Invalid request");
		}
		return Environment.normalize(part);
	}

	@GetMapping("/{name}-{profiles}.properties")
	public ResponseEntity<String> properties(@PathVariable String name, @PathVariable String profiles,
			@RequestParam(defaultValue = "true") boolean resolvePlaceholders) throws IOException {
		return labelledProperties(name, profiles, null, resolvePlaceholders);
	}

	@GetMapping("/{label}/{name}-{profiles}.properties")
	public ResponseEntity<String> labelledProperties(@PathVariable String name, @PathVariable String profiles,
			@PathVariable String label, @RequestParam(defaultValue = "true") boolean resolvePlaceholders)
			throws IOException {
		validateProfiles(profiles);
		Environment environment = labelled(name, profiles, label);
		Map<String, Object> properties = convertToProperties(environment);
		String propertiesString = getPropertiesString(properties);
		if (resolvePlaceholders) {
			propertiesString = resolvePlaceholders(prepareEnvironment(environment), propertiesString);
		}
		return getSuccess(propertiesString);
	}

	@GetMapping("{name}-{profiles}.json")
	public ResponseEntity<String> jsonProperties(@PathVariable String name, @PathVariable String profiles,
			@RequestParam(defaultValue = "true") boolean resolvePlaceholders) throws Exception {
		return labelledJsonProperties(name, profiles, null, resolvePlaceholders);
	}

	@GetMapping("/{label}/{name}-{profiles}.json")
	public ResponseEntity<String> labelledJsonProperties(@PathVariable String name, @PathVariable String profiles,
			@PathVariable String label, @RequestParam(defaultValue = "true") boolean resolvePlaceholders)
			throws Exception {
		validateProfiles(profiles);
		Environment environment = labelled(name, profiles, label);
		Map<String, Object> properties = convertToMap(environment);
		if (resolvePlaceholders) {
			properties = resolveMapPlaceholders(
					prepareEnvironment(environment, this.ignoreUnresolvableNestedPlaceholders), properties);
		}
		String json = this.objectMapper.writeValueAsString(properties);
		return getSuccess(json, MediaType.APPLICATION_JSON);
	}

	private String getPropertiesString(Map<String, Object> properties) {
		StringBuilder output = new StringBuilder();
		for (Entry<String, Object> entry : properties.entrySet()) {
			if (output.length() > 0) {
				output.append("\n");
			}
			output.append(entry.getKey()).append(": ").append(entry.getValue());
		}
		return output.toString();
	}

	@GetMapping({ "/{name}-{profiles}.yml", "/{name}-{profiles}.yaml" })
	public ResponseEntity<String> yaml(@PathVariable String name, @PathVariable String profiles,
			@RequestParam(defaultValue = "true") boolean resolvePlaceholders) throws Exception {
		return labelledYaml(name, profiles, null, resolvePlaceholders);
	}

	@GetMapping({ "/{label}/{name}-{profiles}.yml", "/{label}/{name}-{profiles}.yaml" })
	public ResponseEntity<String> labelledYaml(@PathVariable String name, @PathVariable String profiles,
			@PathVariable String label, @RequestParam(defaultValue = "true") boolean resolvePlaceholders)
			throws Exception {
		validateProfiles(profiles);
		Environment environment = labelled(name, profiles, label);
		Map<String, Object> result = convertToMap(environment);
		if (resolvePlaceholders) {
			result = resolveMapPlaceholders(prepareEnvironment(environment, this.ignoreUnresolvableNestedPlaceholders),
					result);
		}
		if (this.stripDocument && result.size() == 1 && result.keySet().iterator().next().equals("document")) {
			Object value = result.get("document");
			if (value instanceof Collection) {
				return getSuccess(new Yaml().dumpAs(value, Tag.SEQ, FlowStyle.BLOCK));
			}
			else {
				return getSuccess(new Yaml().dumpAs(value, Tag.STR, FlowStyle.BLOCK));
			}
		}
		String yaml = new Yaml().dumpAsMap(result);
		return getSuccess(yaml);
	}

	/**
	 * Method {@code convertToMap} converts an {@code Environment} to a nested Map which
	 * represents a yml/json structure.
	 * @param input the environment to be converted
	 * @return the nested map containing the environment's properties
	 */
	private Map<String, Object> convertToMap(Environment input) {
		// First use the current convertToProperties to get a flat Map from the
		// environment
		Map<String, Object> properties = convertToProperties(input);

		// The root map which holds all the first level properties
		Map<String, Object> rootMap = new LinkedHashMap<>();
		Set<String> keys = properties.keySet();
		Set<String> arrayContainers = arrayContainers(keys);
		boolean dottedKeys = hasDottedKeys(keys, arrayContainers);
		for (Map.Entry<String, Object> entry : properties.entrySet()) {
			String key = entry.getKey();
			Object value = entry.getValue();
			DottedKey dottedKey = dottedKeys ? dottedKey(key, keys, arrayContainers) : DottedKey.NONE;
			PropertyNavigator nav = new PropertyNavigator(key, dottedKey);
			nav.setMapValue(rootMap, value);
		}
		return rootMap;
	}

	/**
	 * Returns whether any key may have to stay dotted: a key is a prefix of another one,
	 * or an array starts where a key continues with a dot. This is only a filter in front
	 * of {@link #dottedKey(String, Set, Set)}, so it may return {@code true} when nothing
	 * stays dotted, but never {@code false} when something does.
	 */
	private static boolean hasDottedKeys(Set<String> keys, Set<String> arrayContainers) {
		int delimited = countDelimitedKeys(keys);
		if (delimited == 0) {
			// No key can stay dotted without a dot or a bracket: skip the sort
			return false;
		}
		if (delimited * SPARSE_DELIMITED_KEYS_RATIO < keys.size()) {
			// Few delimited keys among many flat ones, like a catalog with a handful of
			// Spring style keys: sorting every key costs more than probing the prefixes
			// of the few delimited ones
			return hasDelimitedPrefixKey(keys, arrayContainers);
		}
		return hasPrefixKey(keys, arrayContainers);
	}

	private static int countDelimitedKeys(Set<String> keys) {
		int count = 0;
		for (String key : keys) {
			if (key.indexOf('.') >= 0 || key.indexOf('[') >= 0) {
				count++;
			}
		}
		return count;
	}

	/**
	 * Exact check, same condition as {@link #dottedKey(String, Set, Set)}: some key has a
	 * dot or bracket delimited prefix that is another key, or an array container followed
	 * by a dot. Cost grows with the number of delimiters in the keys.
	 */
	private static boolean hasDelimitedPrefixKey(Set<String> keys, Set<String> arrayContainers) {
		for (String key : keys) {
			for (int i = 1; i < key.length(); i++) {
				char delimiter = key.charAt(i);
				if (delimiter != '.' && delimiter != '[') {
					continue;
				}
				String prefix = key.substring(0, i);
				if (keys.contains(prefix) || (delimiter == '.' && arrayContainers.contains(prefix))) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Cheaper than probing when most keys are delimited. In sorted order a key is
	 * directly followed by the keys it is a prefix of, so this finds out without scanning
	 * every key for its prefixes. A prefix does not have to end at a delimiter, so this
	 * can return {@code true} for flat keys like {@code item} and {@code item_extra}.
	 */
	private static boolean hasPrefixKey(Set<String> keys, Set<String> arrayContainers) {
		TreeSet<String> sorted = new TreeSet<>(keys);
		for (String key : sorted) {
			String next = sorted.higher(key);
			if (next != null && next.startsWith(key)) {
				return true;
			}
		}
		for (String container : arrayContainers) {
			String next = sorted.ceiling(container + ".");
			if (next != null && next.startsWith(container + ".")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Returns the part of {@code key} that is kept dotted rather than nested, because a
	 * shorter key in {@code keys} is a dot or bracket delimited prefix of it and holds a
	 * value where the nested structure would start, or because an array in
	 * {@code arrayContainers} starts where the key continues with a dot. The dotted part
	 * starts after the last dot before the shorter key ends and runs to the end of the
	 * key, like {@code server.timeout.millis} next to {@code hub.server} or {@code b.c}
	 * next to {@code a.b[0]}; when the shorter key is an array element, like {@code a[0]}
	 * next to {@code a[0].c}, only the element reference stays dotted and the rest of the
	 * key is nested under it.
	 */
	private static DottedKey dottedKey(String key, Set<String> keys, Set<String> arrayContainers) {
		int start = -1;
		int end = -1;
		for (int i = 1; i < key.length(); i++) {
			char delimiter = key.charAt(i);
			if (delimiter != '.' && delimiter != '[') {
				continue;
			}
			String prefix = key.substring(0, i);
			if (!keys.contains(prefix) && !(delimiter == '.' && arrayContainers.contains(prefix))) {
				continue;
			}
			if (start >= 0) {
				// A second shorter key: the rest cannot be nested either
				return new DottedKey(start, key.length());
			}
			start = key.lastIndexOf('.', i - 1) + 1;
			if (delimiter == '.' && key.charAt(i - 1) == ']') {
				// An array element: nest the rest under a key naming the element
				end = i;
				continue;
			}
			return new DottedKey(start, key.length());
		}
		return (start >= 0) ? new DottedKey(start, end) : DottedKey.NONE;
	}

	/**
	 * Returns the prefixes of the given keys that are followed by an array index, like
	 * {@code a.b} for {@code a.b[0].c}.
	 */
	private static Set<String> arrayContainers(Set<String> keys) {
		Set<String> containers = new HashSet<>();
		for (String key : keys) {
			for (int open = key.indexOf('['); open >= 0; open = key.indexOf('[', open + 1)) {
				int close = key.indexOf(']', open);
				if (close > open + 1 && key.substring(open + 1, close).chars().allMatch(Character::isDigit)) {
					containers.add(key.substring(0, open));
				}
			}
		}
		return containers;
	}

	@ExceptionHandler(RepositoryException.class)
	public void noSuchLabel(HttpServletResponse response) throws IOException {
		response.sendError(HttpStatus.NOT_FOUND.value());
	}

	@ExceptionHandler(PlaceholderResolutionException.class)
	public ResponseEntity<String> unresolvablePlaceholder(PlaceholderResolutionException e) {
		// Only the placeholder name is reported, not the values, which may be sensitive
		String message = "Could not resolve placeholder '" + e.getPlaceholder() + "'. It is referenced, directly or"
				+ " through another property, by a value in the requested environment. Define the property,"
				+ " use resolvePlaceholders=false, or set"
				+ " spring.cloud.config.server.ignore-unresolvable-nested-placeholders=true.";
		LOG.warn(message + " Cause: " + e.getMessage());
		return new ResponseEntity<>(message, getHttpHeaders(MediaType.TEXT_PLAIN), HttpStatus.BAD_REQUEST);
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public void illegalArgument(HttpServletResponse response) throws IOException {
		response.sendError(HttpStatus.BAD_REQUEST.value());
	}

	@ExceptionHandler(EnvironmentException.class)
	public void environmentException(HttpServletResponse response, EnvironmentException e) throws IOException {
		response.sendError(HttpStatus.INTERNAL_SERVER_ERROR.value(), e.getMessage());
	}

	private void validateProfiles(String profiles) {
		if (profiles.contains("-")) {
			throw new IllegalArgumentException(
					"Properties output not supported for name or profiles containing hyphens");
		}
	}

	private HttpHeaders getHttpHeaders(MediaType mediaType) {
		HttpHeaders httpHeaders = new HttpHeaders();
		httpHeaders.setContentType(mediaType);
		return httpHeaders;
	}

	private ResponseEntity<String> getSuccess(String body) {
		return new ResponseEntity<>(body, getHttpHeaders(MediaType.TEXT_PLAIN), HttpStatus.OK);
	}

	private ResponseEntity<String> getSuccess(String body, MediaType mediaType) {
		return new ResponseEntity<>(body, getHttpHeaders(mediaType), HttpStatus.OK);
	}

	private Map<String, Object> convertToProperties(Environment profiles) {
		List<PropertySource> sources = new ArrayList<>(profiles.getPropertySources());
		Collections.reverse(sources);
		Map<String, Object> combinedMap = new LinkedHashMap<>();
		Map<String, Map<String, Object>> arrayMap = new LinkedHashMap<>();
		for (PropertySource source : sources) {
			@SuppressWarnings("unchecked")
			Map<String, Object> value = (Map<String, Object>) source.getSource();
			Map<String, Map<String, Object>> currentArrayMap = new LinkedHashMap<>();

			for (Entry<String, Object> entry : value.entrySet()) {
				if (!entry.getKey().contains("[")) {
					combinedMap.put(entry.getKey(), entry.getValue());
				}
				else {
					String prefixKey = entry.getKey().substring(0, entry.getKey().indexOf("["));
					currentArrayMap.computeIfAbsent(prefixKey, k -> new LinkedHashMap<>())
						.put(entry.getKey(), entry.getValue());
				}
			}
			// Override array properties by prefix key
			arrayMap.putAll(currentArrayMap);
		}

		// Combine all unique keys for array values into the combined map
		for (Entry<String, Map<String, Object>> entry : arrayMap.entrySet()) {
			combinedMap.putAll(entry.getValue());
		}

		postProcessProperties(combinedMap);
		return combinedMap;
	}

	private void postProcessProperties(Map<String, Object> propertiesMap) {
		propertiesMap.keySet().removeIf(key -> key.equals("spring.profiles"));
		restoreEmptyCollections(propertiesMap);
	}

	/**
	 * Flattened YAML properties represent empty collections as an empty string (see
	 * {@code YamlProcessor#buildFlattenedMap}). When rebuilding nested YAML/JSON, restore
	 * those markers to empty lists unless indexed entries exist for the same prefix.
	 */
	private void restoreEmptyCollections(Map<String, Object> propertiesMap) {
		Set<String> arrayPrefixes = new HashSet<>();
		for (String key : propertiesMap.keySet()) {
			int indexOfBracket = key.indexOf('[');
			if (indexOfBracket > 0) {
				arrayPrefixes.add(key.substring(0, indexOfBracket));
			}
		}
		for (Entry<String, Object> entry : propertiesMap.entrySet()) {
			String key = entry.getKey();
			if (!key.contains("[") && "".equals(entry.getValue()) && !arrayPrefixes.contains(key)) {
				entry.setValue(Collections.emptyList());
			}
		}
	}

	/**
	 * The part of a key, from {@code start} to {@code end} (exclusive), that is kept
	 * dotted rather than nested, see {@link #dottedKey(String, Set, Set)}.
	 */
	private record DottedKey(int start, int end) {

		private static final DottedKey NONE = new DottedKey(-1, -1);

	}

	/**
	 * Class {@code PropertyNavigator} is used to navigate through the property key and
	 * create necessary Maps and Lists making up the nested structure to finally set the
	 * property value at the leaf node.
	 * <p>
	 * The following rules in yml/json are implemented: <pre>
	 * 1. an array element can be:
	 *    - a value (leaf)
	 *    - a map
	 *    - a nested array
	 * 2. a map value can be:
	 *    - a value (leaf)
	 *    - a nested map
	 *    - an array
	 * </pre>
	 */
	private static final class PropertyNavigator {

		private final String propertyKey;

		// Supports keys like org.x and org.x.y like in boot logging: this part
		// of the key stays dotted, next to the shorter key holding a value
		private final DottedKey dottedKey;

		private int currentPos;

		private NodeType valueType;

		private PropertyNavigator(String propertyKey, DottedKey dottedKey) {
			this.propertyKey = propertyKey;
			this.dottedKey = dottedKey;
			this.currentPos = -1;
			this.valueType = NodeType.MAP;
		}

		@SuppressWarnings("unchecked")
		private void setMapValue(Map<String, Object> map, Object value) {
			String key = getKey();
			if (NodeType.MAP.equals(this.valueType)) {
				Map<String, Object> nestedMap;
				if (map.get(key) instanceof Map) {
					nestedMap = (Map<String, Object>) map.get(key);
				}
				else if (map.get(key) != null) {
					// not an object: keep the rest of the key dotted next to it
					map.put(key + this.propertyKey.substring(this.currentPos), value);
					return;
				}
				else {
					// value of key is null
					nestedMap = new LinkedHashMap<>();
					map.put(key, nestedMap);
				}
				setMapValue(nestedMap, value);
			}
			else if (NodeType.ARRAY.equals(this.valueType)) {
				Object existing = map.get(key);
				if (existing != null && !(existing instanceof List)) {
					// not an array: keep the rest of the key dotted next to it
					map.put(key + this.propertyKey.substring(this.currentPos), value);
					return;
				}
				List<Object> list = (List<Object>) existing;
				if (list == null) {
					list = new ArrayList<>();
					map.put(key, list);
				}
				setListValue(list, value);
			}
			else {
				map.put(key, value);
			}
		}

		private void setListValue(List<Object> list, Object value) {
			int index = getIndex();
			// Fill missing elements if needed
			while (list.size() <= index) {
				list.add(null);
			}
			if (NodeType.MAP.equals(this.valueType)) {
				@SuppressWarnings("unchecked")
				Map<String, Object> map = (Map<String, Object>) list.get(index);
				if (map == null) {
					map = new LinkedHashMap<>();
					list.set(index, map);
				}
				setMapValue(map, value);
			}
			else if (NodeType.ARRAY.equals(this.valueType)) {
				@SuppressWarnings("unchecked")
				List<Object> nestedList = (List<Object>) list.get(index);
				if (nestedList == null) {
					nestedList = new ArrayList<>();
					list.set(index, nestedList);
				}
				setListValue(nestedList, value);
			}
			else {
				list.set(index, value);
			}
		}

		private int getIndex() {
			// Consider [
			int start = this.currentPos + 1;

			for (int i = start; i < this.propertyKey.length(); i++) {
				char c = this.propertyKey.charAt(i);
				if (c == ']') {
					this.currentPos = i;
					break;
				}
				else if (!Character.isDigit(c)) {
					throw new IllegalArgumentException("Invalid key: " + this.propertyKey);
				}
			}
			// If no closing ] or if '[]'
			if (this.currentPos < start || this.currentPos == start) {
				throw new IllegalArgumentException("Invalid key: " + this.propertyKey);
			}
			else {
				int index = Integer.parseInt(this.propertyKey.substring(start, this.currentPos));
				// Skip the closing ]
				this.currentPos++;
				if (this.currentPos == this.propertyKey.length()) {
					this.valueType = NodeType.LEAF;
				}
				else {
					switch (this.propertyKey.charAt(this.currentPos)) {
						case '.':
							this.valueType = NodeType.MAP;
							break;
						case '[':
							this.valueType = NodeType.ARRAY;
							break;
						default:
							throw new IllegalArgumentException("Invalid key: " + this.propertyKey);
					}
				}
				return index;
			}
		}

		private String getKey() {
			// Consider initial value or previous char '.' or '['
			int start = this.currentPos + 1;
			if (start == this.dottedKey.start()) {
				this.currentPos = this.dottedKey.end();
				this.valueType = (this.currentPos < this.propertyKey.length()) ? NodeType.MAP : NodeType.LEAF;
				return this.propertyKey.substring(start, this.currentPos);
			}
			int openingBracketPosition = -1;
			for (int i = start; i < this.propertyKey.length(); i++) {
				char currentChar = this.propertyKey.charAt(i);
				if (currentChar == '.') {
					this.valueType = NodeType.MAP;
					this.currentPos = i;
					break;
				}
				else if (currentChar == '[') {
					openingBracketPosition = i;
				}
				else if (currentChar == ']') {
					String bracketContents = this.propertyKey.substring(openingBracketPosition + 1, i);
					try {
						Integer.parseInt(bracketContents);
						this.valueType = NodeType.ARRAY;
						this.currentPos = openingBracketPosition;
						break;
					}
					catch (NumberFormatException e) {
						// This means the key contains a [ and a ] but the contents were
						// not an integer so it's not an array
					}
				}
			}
			// If there's no delimiter then it's a key of a leaf
			if (this.currentPos < start) {
				this.currentPos = this.propertyKey.length();
				this.valueType = NodeType.LEAF;
				// Else if we encounter '..' or '.[' or start of the property is . or [
				// then it's invalid
			}
			else if (this.currentPos == start) {
				throw new IllegalArgumentException("Invalid key: " + this.propertyKey);
			}
			return this.propertyKey.substring(start, this.currentPos);
		}

		private enum NodeType {

			LEAF, MAP, ARRAY

		}

	}

}
