package br.com.searchjob.common.text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text helpers for what goes to the model and what comes back. Everything that comes from
 * a job posting or from the user is untrusted: it is cleaned, cut and put inside a
 * delimited block, and the system message says the block is data, not orders.
 */
public final class PromptText {

	private static final Pattern SCRIPT_OR_STYLE = Pattern.compile("(?is)<(script|style)\\b.*?(</\\1\\s*>|$)");

	private static final Pattern LINE_BREAK_TAGS = Pattern
		.compile("(?i)<\\s*(br|/p|/div|/ul|/ol|/tr|/h[1-6]|/section|/article)\\b[^>]*>");

	private static final Pattern LIST_ITEM = Pattern.compile("(?i)<\\s*li\\b[^>]*>");

	private static final Pattern TAG = Pattern.compile("<[a-zA-Z/!?][^>]*>");

	// A "<" that starts a tag and never closes (the end was cut or the text is hostile)
	private static final Pattern OPEN_TAG_AT_END = Pattern.compile("<[a-zA-Z/!?][^<]*$");

	private static final Pattern ENTITY = Pattern.compile("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);");

	private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]");

	private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

	private PromptText() {
	}

	/**
	 * Plain text of a job description that may be HTML: line breaks and list items are
	 * kept, tags and scripts are dropped, entities are decoded and the result is cut to
	 * {@code max} characters.
	 */
	public static String htmlToText(String html, int max) {
		if (html == null) {
			return "";
		}
		String text = SCRIPT_OR_STYLE.matcher(html).replaceAll(" ");
		text = LINE_BREAK_TAGS.matcher(text).replaceAll("\n");
		text = LIST_ITEM.matcher(text).replaceAll("\n- ");
		text = removeTags(text);
		text = decodeEntities(text);
		return cut(tidy(text), max);
	}

	/**
	 * Removes HTML tags from a text that the model wrote (the screen also escapes HTML;
	 * this is the second wall). Text that is not a tag, such as "3 < 5", stays.
	 */
	public static String stripTags(String text) {
		if (text == null) {
			return "";
		}
		String result = SCRIPT_OR_STYLE.matcher(text).replaceAll("");
		return removeTags(result).strip();
	}

	/** Text typed by a person: control characters out, trimmed, cut. */
	public static String clean(String text, int max) {
		if (text == null) {
			return "";
		}
		return cut(tidy(text), max);
	}

	/**
	 * A block of untrusted text between two marker lines. The marker symbols are removed
	 * from the text, so the text cannot close the block and start giving orders outside
	 * it.
	 */
	public static String block(String label, String text) {
		String safe = (text == null) ? "" : text.replace("<<<", "< < <").replace(">>>", "> > >");
		String name = label.toUpperCase(Locale.ROOT).replace(' ', '_');
		return "<<<" + name + ">>>\n" + safe + "\n<<<END_" + name + ">>>";
	}

	public static String cut(String text, int max) {
		if (text == null) {
			return "";
		}
		return (text.length() <= max) ? text : text.substring(0, max).stripTrailing();
	}

	private static String removeTags(String text) {
		String result = TAG.matcher(text).replaceAll("");
		return OPEN_TAG_AT_END.matcher(result).replaceAll("");
	}

	private static String decodeEntities(String text) {
		Matcher matcher = ENTITY.matcher(text);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			matcher.appendReplacement(out, Matcher.quoteReplacement(decode(matcher.group(1), matcher.group())));
		}
		matcher.appendTail(out);
		return out.toString();
	}

	private static String decode(String name, String original) {
		switch (name) {
			case "amp":
				return "&";
			case "lt":
				return "<";
			case "gt":
				return ">";
			case "quot":
				return "\"";
			case "apos":
				return "'";
			case "nbsp":
				return " ";
			default:
				break;
		}
		if (name.startsWith("#")) {
			try {
				int code = (name.startsWith("#x") || name.startsWith("#X")) ? Integer.parseInt(name.substring(2), 16)
						: Integer.parseInt(name.substring(1));
				if (Character.isValidCodePoint(code) && code > 0) {
					return new String(Character.toChars(code));
				}
			}
			catch (NumberFormatException ex) {
				// keeps the original text
			}
		}
		return original;
	}

	// Control characters out, spaces collapsed, at most one blank line in a row
	private static String tidy(String text) {
		String result = CONTROL.matcher(text.replace("\r\n", "\n").replace('\r', '\n')).replaceAll(" ");
		StringBuilder out = new StringBuilder();
		for (String line : result.split("\n", -1)) {
			out.append(line.replaceAll("[ \\t]+", " ").strip()).append('\n');
		}
		return BLANK_LINES.matcher(out).replaceAll("\n\n").strip();
	}

}
