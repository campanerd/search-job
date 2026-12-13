package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Turns a list item of Meu Padrinho into a {@link Job}. The list does not bring url,
 * description, contract type, city, state or salary (only the detail does), so they stay
 * null. Unknown values of level, area and work mode become null, never an error.
 */
final class MeuPadrinhoJobMapper {

	private final Clock clock;

	MeuPadrinhoJobMapper(Clock clock) {
		this.clock = clock;
	}

	Job toJob(MeuPadrinhoListResponse.Item item) {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(item.nanoId())
			.slug(item.slug())
			.title(item.title())
			.company(item.company())
			.platform(item.platform())
			.level(toLevel(item.level()))
			.area(toArea(item.area()))
			.workMode(toWorkMode(item.workMode()))
			.publishedAt(toDateTime(item.registeredAt()))
			.active(!Boolean.TRUE.equals(item.closed()))
			.syncedAt(LocalDateTime.now(this.clock))
			.build();
	}

	static Level toLevel(String value) {
		return switch (normalize(value)) {
			case "estagio" -> Level.INTERN;
			case "junior" -> Level.JUNIOR;
			case "pleno" -> Level.MID;
			case "senior" -> Level.SENIOR;
			case "especialista" -> Level.SPECIALIST;
			case "techlead" -> Level.TECH_LEAD;
			case "staff" -> Level.STAFF;
			case "coordenador" -> Level.COORDINATOR;
			default -> null;
		};
	}

	/** "GERAL" has no equivalent in {@link Area}, so it becomes null. */
	static Area toArea(String value) {
		return switch (normalize(value)) {
			case "qa" -> Area.QA;
			case "backend" -> Area.BACKEND;
			case "frontend" -> Area.FRONTEND;
			case "fullstack" -> Area.FULLSTACK;
			case "mobile" -> Area.MOBILE;
			case "devops" -> Area.DEVOPS;
			case "dados" -> Area.DATA;
			case "cx" -> Area.CX;
			case "security" -> Area.SECURITY;
			case "ia" -> Area.AI;
			case "produto" -> Area.PRODUCT;
			default -> null;
		};
	}

	static WorkMode toWorkMode(String value) {
		return switch (normalize(value)) {
			case "remoto" -> WorkMode.REMOTE;
			case "hibrido" -> WorkMode.HYBRID;
			case "presencial" -> WorkMode.ONSITE;
			default -> null;
		};
	}

	/** ISO date-time without zone; the fraction may have 5 or 6 digits. */
	static LocalDateTime toDateTime(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalDateTime.parse(value.trim());
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	/** Lower case, no accents, no spaces, hyphens or underscores. */
	private static String normalize(String value) {
		if (value == null) {
			return "";
		}
		return Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.replaceAll("[\\s_-]", "")
			.toLowerCase(Locale.ROOT);
	}

}
