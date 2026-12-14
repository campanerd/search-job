package br.com.searchjob.sync;

import br.com.searchjob.profile.enums.ContractType;

import java.util.List;

/**
 * What the detail of one job gave beyond the list: the description, the application link,
 * the place, the contract type and the technology names. Every field may be null (or
 * empty): what the source did not give stays as it was in the job. The salary is never
 * here (formats differ by source and the table has no currency or period), and neither
 * are data about the person who posted the job.
 */
public record JobDetails(String description, String url, String city, String state, ContractType contractType,
		List<String> technologies) {

	public JobDetails {
		technologies = (technologies == null) ? List.of() : List.copyOf(technologies);
	}

}
