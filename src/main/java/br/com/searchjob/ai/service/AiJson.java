package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.common.text.PromptText;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads what the model answered. Nothing from the model is trusted: the answer must be a
 * JSON object; each field is read by its expected type and anything else is ignored.
 */
final class AiJson {

	/** The answer is never this long; a longer text is not a real answer. */
	private static final int MAX_ANSWER_CHARS = 100_000;

	private AiJson() {
	}

	/**
	 * Parses the JSON object of the answer. Tolerates a markdown fence around it and text
	 * before or after it (takes from the first "{" to the last "}").
	 */
	static JsonNode parseObject(JsonMapper jsonMapper, String text) {
		if (text == null || text.length() > MAX_ANSWER_CHARS) {
			throw AiException.invalidResponse("o texto veio vazio ou grande demais");
		}
		int start = text.indexOf('{');
		int end = text.lastIndexOf('}');
		if (start < 0 || end <= start) {
			throw AiException.invalidResponse("não veio um objeto JSON");
		}
		try {
			JsonNode node = jsonMapper.readTree(text.substring(start, end + 1));
			if (node == null || !node.isObject()) {
				throw AiException.invalidResponse("não veio um objeto JSON");
			}
			return node;
		}
		catch (JacksonException ex) {
			throw AiException.invalidResponse("o JSON está malformado");
		}
	}

	/** The text of a string field, cleaned of tags and cut; null if missing or blank. */
	static String text(JsonNode node, int max) {
		if (node == null || !node.isString()) {
			return null;
		}
		String value = PromptText.stripTags(node.stringValue());
		if (value.isEmpty()) {
			return null;
		}
		return PromptText.cut(value, max);
	}

	/** The items of an array field that are strings (others are ignored). */
	static List<JsonNode> items(JsonNode node) {
		List<JsonNode> items = new ArrayList<>();
		if (node != null && node.isArray()) {
			node.forEach(items::add);
		}
		return items;
	}

	/**
	 * The value of an enum written in any case, with spaces or hyphens; null if unknown.
	 */
	static <E extends Enum<E>> E enumValue(Class<E> type, JsonNode node) {
		if (node == null || !node.isString()) {
			return null;
		}
		String name = node.stringValue().strip().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
		for (E constant : type.getEnumConstants()) {
			if (constant.name().equals(name)) {
				return constant;
			}
		}
		return null;
	}

}
