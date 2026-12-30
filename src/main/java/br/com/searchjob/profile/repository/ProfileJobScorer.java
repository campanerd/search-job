package br.com.searchjob.profile.repository;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pontuação de uma vaga para um perfil, em memória e sem Spring. Os filtros de atributo
 * (nível, área, modalidade, contrato, cidade, estado e salário) já eliminaram vagas no
 * SQL; aqui só se descobre o que ficou desconhecido e se aplicam as tecnologias.
 */
final class ProfileJobScorer {

	/**
	 * Melhor primeiro: pontuação maior, tecnologias conhecidas antes das desconhecidas,
	 * publicada mais recentemente (sem data por último) e id maior.
	 */
	static final Comparator<Evaluation> BEST_FIRST = Comparator.comparingInt(Evaluation::score)
		.reversed()
		.thenComparing(Comparator.comparing(Evaluation::technologiesKnown).reversed())
		.thenComparing((Evaluation evaluation) -> evaluation.job().getPublishedAt(),
				Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder()))
		.thenComparing((Evaluation evaluation) -> evaluation.job().getId(), Comparator.reverseOrder());

	/**
	 * Mais recente primeiro (sem data por último), depois pontuação maior e id maior.
	 */
	static final Comparator<Evaluation> NEWEST_FIRST = Comparator
		.comparing((Evaluation evaluation) -> evaluation.job().getPublishedAt(),
				Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder()))
		.thenComparing(Comparator.comparingInt(Evaluation::score).reversed())
		.thenComparing((Evaluation evaluation) -> evaluation.job().getId(), Comparator.reverseOrder());

	private ProfileJobScorer() {
	}

	/**
	 * Resultado de uma vaga que ficou. Os nomes das tecnologias vêm ordenados sem
	 * diferenciar maiúsculas.
	 */
	record Evaluation(Job job, int score, boolean technologiesKnown, List<String> matchedPreferred,
			List<String> matchedRequired, List<String> unknownFields) {
	}

	/**
	 * Avalia a vaga: {@code null} se ela é eliminada (falta uma tecnologia REQUIRED ou
	 * tem uma AVOID). {@code jobTechnologyIds} são os ids das tecnologias da vaga (vazio
	 * = desconhecidas) e {@code technologyNames} traz o nome de cada tecnologia do
	 * perfil.
	 */
	static Evaluation evaluate(Job job, Profile profile, List<ProfileTechnology> profileTechnologies,
			Set<Long> jobTechnologyIds, Map<Long, String> technologyNames) {
		boolean known = !jobTechnologyIds.isEmpty();
		int score = 0;
		List<String> preferred = new ArrayList<>();
		List<String> required = new ArrayList<>();
		if (known) {
			for (ProfileTechnology link : profileTechnologies) {
				boolean has = jobTechnologyIds.contains(link.getTechnologyId());
				String name = technologyNames.getOrDefault(link.getTechnologyId(), "");
				switch (link.getRequirement()) {
					case REQUIRED -> {
						if (!has) {
							return null;
						}
						required.add(name);
					}
					case AVOID -> {
						if (has) {
							return null;
						}
					}
					case PREFERRED -> {
						if (has) {
							score += link.getWeight();
							preferred.add(name);
						}
					}
				}
			}
		}
		preferred.sort(String.CASE_INSENSITIVE_ORDER);
		required.sort(String.CASE_INSENSITIVE_ORDER);
		return new Evaluation(job, score, known, preferred, required, unknownFields(job, profile));
	}

	// Filtro preenchido no perfil e dado ausente na vaga: não dá para conferir
	static List<String> unknownFields(Job job, Profile profile) {
		List<String> unknown = new ArrayList<>();
		if (profile.getLevel() != null && job.getLevel() == null) {
			unknown.add("level");
		}
		if (profile.getArea() != null && job.getArea() == null) {
			unknown.add("area");
		}
		if (profile.getWorkMode() != null && job.getWorkMode() == null) {
			unknown.add("workMode");
		}
		if (profile.getContractType() != null && job.getContractType() == null) {
			unknown.add("contractType");
		}
		if (hasText(profile.getCity()) && job.getCity() == null) {
			unknown.add("city");
		}
		if (hasText(profile.getState()) && job.getState() == null) {
			unknown.add("state");
		}
		if (profile.getMinSalary() != null && job.getSalaryMin() == null && job.getSalaryMax() == null) {
			unknown.add("salary");
		}
		return unknown;
	}

	static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}

}
