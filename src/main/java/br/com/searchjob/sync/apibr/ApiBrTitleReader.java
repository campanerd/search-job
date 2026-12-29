package br.com.searchjob.sync.apibr;

import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the level and the work mode written in the title of an API BR issue ("[Remoto]
 * Desenvolvedor Java SR"), for the many issues without a label for them.
 * <p>
 * A wrong value is worse than none: a job without the field stays in the list of a
 * profile, and one with the wrong value leaves it. So the answer is null whenever the
 * title is not clear:
 * <ul>
 * <li>two levels or two work modes ("JR e PL", "Remoto ou presencial");</li>
 * <li>a denied word ("não remoto");</li>
 * <li>a work mode that is only part of the story ("remoto durante a pandemia",
 * "presencial 2x por semana").</li>
 * </ul>
 * Case and accents are ignored and a word is never cut ("PL" is not in "Plataforma" nor
 * "SR" in "SRE"). The words that mean something else next to another one ("PL/SQL", "lead
 * generation", "sensoriamento remoto", "app híbrido") are not counted.
 */
final class ApiBrTitleReader {

	private static final Map<Level, Pattern> LEVELS = Map.of(Level.INTERN,
			word("estagi(?:o|ari[oa])s?|intern(?:ship)?s?"), Level.JUNIOR, word("junior(?:e?s)?|jrs?"), Level.MID,
			// "em pleno crescimento"; "PL/SQL", "PL/I" and the exam "PL-300"
			word("(?<!\\bem )plen[oa]s?|pl(?! ?[/-]? ?(?:pg)?sql|/i\\b|-\\d{3}\\b(?!%))|mid"), Level.SENIOR,
			// Senior Sistemas is a company
			word("senior(?:e?s)?(?! sistemas)|sr"), Level.SPECIALIST, word("especialistas?"), Level.TECH_LEAD,
			word("tech[ -]?leads?|(?<!\\b(?:de|do|por|per|to|will) )"
					+ "lead(?![ -](?:gen|generation|time|scoring|nurturing|management|qualification))"),
			Level.COORDINATOR, word("coordenador(?:es|as?)?"));

	private static final Map<WorkMode, Pattern> WORK_MODES = Map.of(WorkMode.REMOTE,
			word("(?<!\\b(?:sensoriamento|acesso|controle) )remot[oa]s?"
					+ "|remote(?![ -](?:sensing|access|control|friendly))|home[ -]?office"),
			WorkMode.HYBRID,
			word("(?<!\\b(?:apps?|aplicativos?|mobile|nuvem) )hibrid[oa]s?|hybrid(?![ -](?:cloud|mobile|apps?))"),
			WorkMode.ONSITE, word("presencia(?:l|is)|on[ -]?site"));

	/** What makes a remote or on-site job not entirely so. */
	private static final Pattern PARTIAL = word(
			"\\d+ ?x|dias?|days?|vez(?:es)?|semi|parcial(?:mente)?|inicialmente|pandemia|quarentena|covid");

	/**
	 * "não remoto", "não é remoto", "sem remoto", "non-remote": the end of the text
	 * before.
	 */
	private static final Pattern DENIED_BEFORE = Pattern
		.compile("(?<![a-z0-9])(?:(?:nao|not)(?: [a-z0-9]+){0,2}|sem|non|no)[ -]$");

	/** "remoto: não": the start of the text after. */
	private static final Pattern DENIED_AFTER = Pattern.compile("^[:?]? nao(?![a-z0-9])");

	private ApiBrTitleReader() {
	}

	/** The level the title says, or null if it says none or is not clear. */
	static Level levelOf(String title) {
		return onlyOne(NameMatcher.normalize(title), LEVELS);
	}

	/** The work mode the title says, or null if it says none or is not clear. */
	static WorkMode workModeOf(String title) {
		String text = NameMatcher.normalize(title);
		WorkMode mode = onlyOne(text, WORK_MODES);
		return (mode != WorkMode.HYBRID && PARTIAL.matcher(text).find()) ? null : mode;
	}

	private static <E> E onlyOne(String text, Map<E, Pattern> patterns) {
		E found = null;
		for (Map.Entry<E, Pattern> entry : patterns.entrySet()) {
			Matcher matcher = entry.getValue().matcher(text);
			while (matcher.find()) {
				boolean another = found != null && found != entry.getKey();
				if (another || DENIED_BEFORE.matcher(text.substring(0, matcher.start())).find()
						|| DENIED_AFTER.matcher(text.substring(matcher.end())).find()) {
					return null;
				}
				found = entry.getKey();
			}
		}
		return found;
	}

	/** Whole words only: no letter or digit before or after. */
	private static Pattern word(String alternatives) {
		return Pattern.compile("(?<![a-z0-9])(?:" + alternatives + ")(?![a-z0-9])");
	}

}
