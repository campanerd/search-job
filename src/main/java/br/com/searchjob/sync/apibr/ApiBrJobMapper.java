package br.com.searchjob.sync.apibr;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns one issue of the API BR into a {@link Job}. The issue brings title, link, dates
 * and labels; it does not bring the description, the company, the salary or the place
 * (except when a label has it), so those stay null. When no label gives the level or the
 * work mode, the title is read ({@link ApiBrTitleReader}). The author of the issue
 * ({@code user}) is personal data and is never read.
 */
final class ApiBrJobMapper {

	private static final Logger log = LoggerFactory.getLogger(ApiBrJobMapper.class);

	private static final int EXTERNAL_ID_MAX = 50;

	private static final int TITLE_MAX = 255;

	private static final int URL_MAX = 1000;

	private static final int PLATFORM_MAX = 50;

	/** Link of a GitHub issue, as the site address or as the GitHub API address. */
	private static final Pattern GITHUB_ISSUE = Pattern.compile(
			"^https?://(?:api\\.github\\.com/repos|(?:www\\.)?github\\.com)/([^/]+)/([^/]+)/issues/(\\d+)/?$",
			Pattern.CASE_INSENSITIVE);

	/**
	 * A job, the technology names found in its labels (empty when there were none) and
	 * the labels nobody understood.
	 */
	record Mapped(Job job, List<String> technologies, List<String> unmapped) {

	}

	private final Clock clock;

	ApiBrJobMapper(Clock clock) {
		this.clock = clock;
	}

	/** Same as the other one, with no technology of the table to look for. */
	Mapped toJob(JsonNode item, String repository) {
		return toJob(item, repository, Map.of());
	}

	/**
	 * Returns null (with a log line) when the item cannot become a job.
	 * @param technologyIndex the technologies already in the table (see
	 * {@link ApiBrLabelTranslator#technologyIndex})
	 */
	Mapped toJob(JsonNode item, String repository, Map<String, String> technologyIndex) {
		if (item == null || !item.isObject()) {
			log.warn("Skipping an API BR item that is not an object");
			return null;
		}
		String title = text(item.get("title"));
		String url = text(item.get("url"));
		if (title == null || url == null) {
			log.warn("Skipping an API BR item without title or url");
			return null;
		}
		if (url.length() > URL_MAX) {
			log.warn("Skipping an API BR item whose url is longer than {} characters", URL_MAX);
			return null;
		}
		ApiBrLabelTranslator.Traits traits = ApiBrLabelTranslator.translate(labelNames(item.get("labels")),
				technologyIndex);
		String jobTitle = cut(title, TITLE_MAX);
		Job job = Job.builder()
			.source(Source.API_BR)
			.externalId(externalId(url))
			.title(jobTitle)
			.platform((repository == null) ? "GITHUB" : cut(repository, PLATFORM_MAX))
			.url(url)
			.level(traits.level())
			.workMode(traits.workMode())
			.contractType(traits.contractType())
			.city(traits.city())
			.state(traits.state())
			.publishedAt(toDateTime(text(item.get("created_at"))))
			.active(!traits.brokenLink())
			.syncedAt(LocalDateTime.now(this.clock))
			.build();
		job.fillMissing(ApiBrTitleReader.levelOf(jobTitle), ApiBrTitleReader.workModeOf(jobTitle));
		return new Mapped(job, traits.technologies(), traits.unmapped());
	}

	/**
	 * A stable id for the issue, at most 50 characters (the size of the column). A GitHub
	 * issue becomes {@code owner/repo#number}; any other link is used without the scheme.
	 * When the result is still longer than 50 characters, it becomes {@code sha256:}
	 * followed by the first 40 hex digits of the SHA-256 of the link. The same link
	 * always gives the same id.
	 */
	static String externalId(String url) {
		String link = url.trim();
		String id;
		Matcher github = GITHUB_ISSUE.matcher(link);
		if (github.matches()) {
			id = (github.group(1) + "/" + github.group(2)).toLowerCase(Locale.ROOT) + "#" + github.group(3);
		}
		else {
			id = link.replaceFirst("(?i)^https?://", "");
		}
		if (id.length() <= EXTERNAL_ID_MAX) {
			return id;
		}
		return "sha256:" + sha256(link).substring(0, 40);
	}

	/** Label names; keeps only labels of type "label" (topic and APIBr are ignored). */
	private static List<String> labelNames(JsonNode labels) {
		List<String> names = new ArrayList<>();
		if (labels == null || !labels.isArray()) {
			return names;
		}
		for (JsonNode label : labels) {
			if (label.isString()) {
				names.add(label.stringValue());
			}
			else if (label.isObject()) {
				String type = text(label.get("type"));
				String name = text(label.get("name"));
				if (name != null && (type == null || type.equalsIgnoreCase("label"))) {
					names.add(name);
				}
			}
		}
		return names;
	}

	/**
	 * The created_at of the issue (an instant, normally ending in Z) in the clock zone.
	 */
	private LocalDateTime toDateTime(String value) {
		if (value == null) {
			return null;
		}
		try {
			return LocalDateTime.ofInstant(Instant.parse(value), this.clock.getZone());
		}
		catch (DateTimeParseException ex) {
			// not a plain instant, try with an offset, then without any zone
		}
		try {
			return OffsetDateTime.parse(value).atZoneSameInstant(this.clock.getZone()).toLocalDateTime();
		}
		catch (DateTimeParseException ex) {
			// no offset
		}
		try {
			return LocalDateTime.parse(value);
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	/** The trimmed text of a string node; null when missing, not a string or blank. */
	static String text(JsonNode node) {
		if (node == null || !node.isString()) {
			return null;
		}
		String value = node.stringValue().trim();
		return value.isEmpty() ? null : value;
	}

	private static String cut(String value, int max) {
		return (value.length() <= max) ? value : value.substring(0, max);
	}

	private static String sha256(String value) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is always available", ex);
		}
	}

}
