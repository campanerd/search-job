package br.com.searchjob.common.text;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares names of technologies and requirements without caring for case or accents. Two
 * names match when the words of one appear, in order and together, inside the other:
 * "Java" matches "Java 17" and "Spring" matches "Spring Boot", but "Java" does not match
 * "JavaScript" and "SQL" does not match "MySQL" (a word is never cut).
 */
public final class NameMatcher {

	private NameMatcher() {
	}

	/** Lower case, no accents, single spaces. */
	public static String normalize(String name) {
		if (name == null) {
			return "";
		}
		String decomposed = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
		return decomposed.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
	}

	/** Words of a text: letters and digits, keeping the "+" and "#" of "C++" and "C#". */
	public static List<String> words(String text) {
		List<String> words = new ArrayList<>();
		for (String word : normalize(text).split("[^a-z0-9+#]+")) {
			if (!word.isEmpty()) {
				words.add(word);
			}
		}
		return words;
	}

	public static boolean matches(String a, String b) {
		List<String> first = words(a);
		List<String> second = words(b);
		if (first.isEmpty() || second.isEmpty()) {
			return false;
		}
		return containsRun(first, second) || containsRun(second, first);
	}

	/**
	 * True when the words of {@code name} appear, together and in order, in the text. A
	 * name of one or two letters ("Go", "R") is never found this way: in a free text it
	 * would match ordinary words, and the user declares those in the skills.
	 */
	public static boolean mentions(String text, String name) {
		List<String> needle = words(name);
		return !needle.isEmpty() && isDistinctive(name) && containsRun(words(text), needle);
	}

	private static boolean isDistinctive(String name) {
		String normalized = normalize(name);
		return normalized.chars().filter(Character::isLetterOrDigit).count() >= 3 || normalized.contains("+")
				|| normalized.contains("#");
	}

	private static boolean containsRun(List<String> haystack, List<String> needle) {
		if (needle.size() > haystack.size()) {
			return false;
		}
		for (int start = 0; start + needle.size() <= haystack.size(); start++) {
			if (haystack.subList(start, start + needle.size()).equals(needle)) {
				return true;
			}
		}
		return false;
	}

}
