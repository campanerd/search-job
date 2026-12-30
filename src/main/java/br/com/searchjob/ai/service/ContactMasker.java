package br.com.searchjob.ai.service;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Takes contact data and documents out of a résumé before it goes to the model: e-mails,
 * links, phones, Brazilian and Portuguese document numbers, postal codes and the date of
 * birth. It works by format, so it does not find everything (a street or a name written
 * in the text stays).
 */
final class ContactMasker {

	static final String MARK = "[removido]";

	// The quantifiers have limits, so a hostile text cannot make them slow
	private static final List<Pattern> PATTERNS = List.of(
			Pattern.compile("[\\w.+-]{1,64}\\s?@\\s?[\\w-]{1,63}(?:\\.[\\w-]{1,63}){1,4}"),
			Pattern.compile("(?i)(?:https?://|www\\.)\\S{1,300}"),
			Pattern.compile("(?i)\\b(?:[\\w-]{1,30}\\.){0,2}(?:linkedin|github|gitlab|bitbucket|instagram|facebook)"
					+ "\\.(?:com|io)(?:\\.br)?/\\S{0,200}"),
			Pattern.compile(
					"(?i)(?:(?:data de )?nascimento|nascid[oa] em|nasc\\.?|birth)\\W{0,10}\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4}"),
			// CPF, RG, CEP
			Pattern.compile("(?<!\\d)\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}(?!\\d)"),
			Pattern.compile("(?<!\\d)\\d{1,2}\\.\\d{3}\\.\\d{3}-[\\dxX](?!\\d)"),
			Pattern.compile("(?<!\\d)\\d{5}-\\d{3}(?!\\d)"),
			// phones: with +country, with area code, a cell phone without it, and 9 or
			// more
			// digits in a row (also CPF and NIF without dots)
			Pattern.compile("\\+\\d{1,3}[\\s.()-]{0,3}\\d[\\d\\s.()-]{5,16}\\d"),
			Pattern.compile("(?<!\\d)\\(?\\d{2}\\)?[\\s.-]{0,2}9?\\d{4}[\\s.-]\\d{4}(?!\\d)"),
			Pattern.compile("(?<!\\d)9\\d{4}[\\s.-]?\\d{4}(?!\\d)"),
			Pattern.compile("(?<!\\d)[1-9]\\d{2} \\d{3} \\d{3}(?!\\d)"), Pattern.compile("(?<!\\d)\\d{9,14}(?!\\d)"));

	private ContactMasker() {
	}

	static String mask(String text) {
		String masked = text;
		for (Pattern pattern : PATTERNS) {
			masked = pattern.matcher(masked).replaceAll(MARK);
		}
		return masked;
	}

}
