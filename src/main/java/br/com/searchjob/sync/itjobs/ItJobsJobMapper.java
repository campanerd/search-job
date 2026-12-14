package br.com.searchjob.sync.itjobs;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.WorkMode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Turns an item of ITJobs.pt into a {@link Job}.
 * <p>
 * What ITJobs does not say stays null: level, area and technologies (it has no field for
 * them). The salary also stays null on purpose: ITJobs gives annual gross euros, and
 * {@code job} has no currency or period. Company contacts and anything about the person
 * who posted the job are never read. Unknown values of work model and contract become
 * null, never an error.
 */
final class ItJobsJobMapper {

	/** Written in {@code Job.platform}. */
	static final String PLATFORM = "ITJOBS";

	private static final DateTimeFormatter PUBLISHED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

	/**
	 * Appendix "Location" of the documentation: international, not a place in Portugal.
	 */
	private static final String INTERNATIONAL_LOCATION_ID = "29";

	private final Clock clock;

	ItJobsJobMapper(Clock clock) {
		this.clock = clock;
	}

	Job toJob(ItJobsResponse.Item item) {
		return Job.builder()
			.source(Source.ITJOBS)
			.externalId(item.id().trim())
			.slug(limit(blankToNull(item.slug()), 255))
			.title(limit(item.title().trim(), 255))
			.company(limit(companyName(item), 255))
			.platform(PLATFORM)
			.url(limit(blankToNull(item.url()), 1000))
			.description(blankToNull(item.body()))
			.workMode(toWorkMode(item.workModel()))
			.contractType(toContractType(item.contracts()))
			.city(limit(toCity(item.locations()), 100))
			.publishedAt(toDateTime(item.publishedAt()))
			.active(true)
			.syncedAt(LocalDateTime.now(this.clock))
			.build();
	}

	private static String companyName(ItJobsResponse.Item item) {
		return (item.company() == null) ? null : blankToNull(item.company().name());
	}

	/** Appendix "Work model": 0 on-site, 1 remote, 2 hybrid. */
	static WorkMode toWorkMode(String value) {
		if (value == null) {
			return null;
		}
		return switch (value.trim()) {
			case "0" -> WorkMode.ONSITE;
			case "1" -> WorkMode.REMOTE;
			case "2" -> WorkMode.HYBRID;
			default -> null;
		};
	}

	/**
	 * Appendix "Contract": 1 fixed-term and 2 permanent are employment contracts (CLT); 4
	 * services provision is PJ; the internships (3 and 5) have no equivalent. When a job
	 * lists several contracts, the first one that has an equivalent wins.
	 */
	static ContractType toContractType(List<ItJobsResponse.Named> contracts) {
		if (contracts == null) {
			return null;
		}
		for (ItJobsResponse.Named contract : contracts) {
			ContractType type = (contract == null) ? null : toContractType(contract.id());
			if (type != null) {
				return type;
			}
		}
		return null;
	}

	static ContractType toContractType(String contractId) {
		if (contractId == null) {
			return null;
		}
		return switch (contractId.trim()) {
			case "1", "2" -> ContractType.CLT;
			case "4" -> ContractType.PJ;
			default -> null;
		};
	}

	/** The ids that the API filter {@code contract} uses for a contract type of ours. */
	static List<String> contractIds(ContractType type) {
		return switch (type) {
			case CLT -> List.of("1", "2");
			case PJ -> List.of("4");
		};
	}

	/**
	 * The documentation lists districts (Lisboa, Porto...), which is the closest thing to
	 * a city. With several locations the first one is used. "International" is not a
	 * place, so it becomes null. {@code state} is never filled: Portugal has no states.
	 */
	static String toCity(List<ItJobsResponse.Named> locations) {
		if (locations == null) {
			return null;
		}
		for (ItJobsResponse.Named location : locations) {
			if (location == null || blankToNull(location.name()) == null) {
				continue;
			}
			if (INTERNATIONAL_LOCATION_ID.equals(location.id())) {
				return null;
			}
			return location.name().trim();
		}
		return null;
	}

	/** Format of the documentation: {@code 2015-06-23 10:28:33}, no time zone. */
	static LocalDateTime toDateTime(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String text = value.trim();
		try {
			return LocalDateTime.parse(text, PUBLISHED_AT);
		}
		catch (DateTimeParseException ex) {
			// maybe ISO with a "T"
		}
		try {
			return LocalDateTime.parse(text);
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	private static String blankToNull(String value) {
		return (value == null || value.isBlank()) ? null : value.trim();
	}

	private static String limit(String value, int max) {
		return (value == null || value.length() <= max) ? value : value.substring(0, max);
	}

}
