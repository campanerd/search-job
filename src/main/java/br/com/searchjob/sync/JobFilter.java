package br.com.searchjob.sync;

import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Filter sent to a job source. It uses our own enums; each source translates them to the
 * values of its API. Empty sets and a blank term mean "no filter" for that field.
 */
public record JobFilter(Set<Level> levels, Set<Area> areas, Set<WorkMode> workModes, Set<ContractType> contractTypes,
		String searchTerm) {

	public JobFilter {
		levels = copy(levels);
		areas = copy(areas);
		workModes = copy(workModes);
		contractTypes = copy(contractTypes);
		searchTerm = (searchTerm == null || searchTerm.isBlank()) ? null : searchTerm.trim();
	}

	public static JobFilter empty() {
		return new JobFilter(null, null, null, null, null);
	}

	private static <T> Set<T> copy(Set<T> values) {
		return (values == null) ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(values));
	}

}
