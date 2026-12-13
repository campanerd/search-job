package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;

import java.util.Collection;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Builds the key that identifies a search: the source plus the filter, normalized and
 * deterministic. Profiles with the same filter get the same key, so they share one search
 * (and one request to the source).
 * <p>
 * Normalization: the values of each set are sorted by name (the order in the set does not
 * matter), empty sets are written as empty, and the search term is trimmed and lowercased
 * (blank or null means no term). Example:
 * {@code MEU_PADRINHO|levels=JUNIOR,MID|areas=BACKEND|workModes=|contractTypes=|term=java}.
 */
public final class SearchKeys {

	/** Size of the {@code query_key} column. */
	public static final int MAX_LENGTH = 500;

	private SearchKeys() {
	}

	/**
	 * @throws IllegalArgumentException if the key is longer than {@link #MAX_LENGTH} (it
	 * is never truncated, because two filters could end up with the same key)
	 */
	public static String of(Source source, JobFilter filter) {
		String key = source.name() + "|levels=" + join(filter.levels()) + "|areas=" + join(filter.areas())
				+ "|workModes=" + join(filter.workModes()) + "|contractTypes=" + join(filter.contractTypes()) + "|term="
				+ term(filter.searchTerm());
		if (key.length() > MAX_LENGTH) {
			throw new IllegalArgumentException(
					"Search key has " + key.length() + " characters; the limit is " + MAX_LENGTH);
		}
		return key;
	}

	private static String join(Collection<? extends Enum<?>> values) {
		return values.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
	}

	private static String term(String searchTerm) {
		return (searchTerm == null) ? "" : searchTerm.trim().toLowerCase(Locale.ROOT);
	}

}
