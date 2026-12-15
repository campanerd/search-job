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

	// Names of tags that end a line, and of the list item; looked for by lookingAt at the
	// place of a "<" (see convertTags). A tag that is neither is just dropped.
	private static final Pattern LINE_BREAK_NAME = Pattern
		.compile("(?i)(br|/p|/div|/ul|/ol|/tr|/h[1-6]|/section|/article)\\b");

	private static final Pattern LIST_ITEM_NAME = Pattern.compile("(?i)li\\b");

	// The longest name above is "/article" (8 characters); one more for the word boundary
	private static final int MAX_NAME_LOOKAHEAD = 9;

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
		text = convertTags(text, true);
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
		return convertTags(result, false).strip();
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

	/**
	 * Drops every tag in ONE pass over the text (the cost grows with the length of the
	 * text, not with its square: patterns like {@code <[a-z][^>]*>} look for the closing
	 * sign from every opening one and, with many openings and no closing sign, are slow).
	 * A tag is a "<" followed by a letter, "/", "!" or "?", up to the first ">". With
	 * {@code breaks} true, the end of a block ("br", "/p", "/div", ...) becomes a line
	 * break and a list item becomes "- " on a new line (a "<" followed by spaces before
	 * the name counts too). A "<" that does not start a tag ("3 < 5") stays.
	 * <p>
	 * A tag that never closes (the end was cut or the text is hostile) has no ">" after
	 * it, so no later "<" closes either; as always, only the last fragment that looks
	 * like a tag is dropped and the text before it is kept.
	 */
	private static String convertTags(String text, boolean breaks) {
		int length = text.length();
		StringBuilder out = new StringBuilder(length);
		Matcher lineBreak = LINE_BREAK_NAME.matcher(text);
		Matcher listItem = LIST_ITEM_NAME.matcher(text);
		int i = 0;
		while (i < length) {
			int open = text.indexOf('<', i);
			if (open < 0) {
				out.append(text, i, length);
				break;
			}
			out.append(text, i, open);
			int name = open + 1;
			while (breaks && name < length && Character.isWhitespace(text.charAt(name))) {
				name++;
			}
			boolean isLineBreak = breaks && startsWith(lineBreak, name, length);
			boolean isListItem = breaks && !isLineBreak && startsWith(listItem, name, length);
			boolean isTag = isLineBreak || isListItem || (open + 1 < length && isTagStart(text.charAt(open + 1)));
			if (!isTag) {
				out.append('<');
				i = open + 1;
				continue;
			}
			int close = text.indexOf('>', open + 1);
			if (close < 0) {
				appendWithoutLastOpenTag(out, text, open);
				break;
			}
			out.append(isLineBreak ? "\n" : isListItem ? "\n- " : "");
			i = close + 1;
		}
		return out.toString();
	}

	private static boolean startsWith(Matcher matcher, int from, int length) {
		matcher.region(from, Math.min(length, from + MAX_NAME_LOOKAHEAD));
		matcher.useTransparentBounds(true);
		return matcher.lookingAt();
	}

	private static boolean isTagStart(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '/' || c == '!' || c == '?';
	}

	// The text from "open" on has no ">": it is kept as text, except a last "<" that
	// starts
	// a tag and has no other "<" after it, which is dropped with what follows it
	private static void appendWithoutLastOpenTag(StringBuilder out, String text, int open) {
		int last = text.lastIndexOf('<');
		boolean lastIsTag = last + 1 < text.length() && isTagStart(text.charAt(last + 1));
		out.append(text, open, lastIsTag ? last : text.length());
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
