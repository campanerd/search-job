package br.com.searchjob.profile.repository;

import br.com.searchjob.common.PageResponse;
import br.com.searchjob.job.JobLinks;
import br.com.searchjob.job.dto.JobListFilter;
import br.com.searchjob.job.dto.JobResponse;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobQuery;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.dto.ProfileJobMatchResponse;
import br.com.searchjob.profile.enums.JobSort;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileJobScorer.Evaluation;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Busca de vagas para um perfil (só leitura). Regras:
 * <ul>
 * <li>só vagas ativas;</li>
 * <li>cada filtro preenchido no perfil (level, area, workMode, contractType, city, state,
 * minSalary) elimina a vaga que não combina; se o dado da vaga é desconhecido (nulo), a
 * vaga fica e o campo vai em {@code unknownFields}. Salário: usa {@code salaryMax} (ou
 * {@code salaryMin} se não houver) e só elimina se for menor que {@code minSalary};</li>
 * <li>tecnologias (por id): REQUIRED elimina a vaga que não tem; AVOID elimina a que tem;
 * PREFERRED soma o {@code weight}. Vaga sem nenhuma tecnologia no banco não é eliminada
 * por REQUIRED nem soma nada ({@code technologiesKnown = false});</li>
 * <li>ordem: pontuação, tecnologias conhecidas, data de publicação e id (ver
 * {@link ProfileJobScorer#BEST_FIRST}) ou, com {@link JobSort#NEWEST}, data de
 * publicação, pontuação e id (ver {@link ProfileJobScorer#NEWEST_FIRST});</li>
 * <li>vagas com o mesmo título e empresa (aparados, sem diferenciar maiúsculas) viram um
 * item só, o melhor (pela pontuação, em qualquer ordem), com as outras em
 * {@code duplicateJobIds}. Vaga sem empresa não é agrupada.</li>
 * </ul>
 *
 * <p>
 * Desempenho: o SQL só aplica os filtros de atributo; as tecnologias dos candidatos são
 * lidas em lote e a pontuação, o agrupamento e a paginação são feitos em memória sobre
 * todos os candidatos. Isso é aceitável para o uso local de hoje, mas não escala para
 * milhões de vagas. As consultas com {@code IN} são feitas em blocos de
 * {@value #CHUNK_SIZE} porque o banco limita as variáveis de uma consulta.
 * </p>
 *
 * <p>
 * Cidade e estado são comparados com {@code lower()} do banco e sem ignorar acentos ("sao
 * paulo" não casa com "são paulo").
 * </p>
 */
@Component
@RequiredArgsConstructor
public class ProfileJobSearch {

	static final int CHUNK_SIZE = 500;

	private final ProfileQuery profileQuery;

	private final ProfileTechnologyRepository profileTechnologyRepository;

	private final JobRepository jobRepository;

	private final JobTechnologyRepository jobTechnologyRepository;

	private final TechnologyRepository technologyRepository;

	/**
	 * Uma página das vagas do perfil. {@code page} começa em 0; quem chama valida
	 * {@code page >= 0} e {@code size >= 1}. Perfil inexistente dá 404.
	 */
	@Transactional(readOnly = true)
	public PageResponse<ProfileJobMatchResponse> search(Long userId, Long profileId, JobSort sort, int page, int size) {
		Profile profile = this.profileQuery.getProfile(userId, profileId);
		List<ProfileTechnology> profileTechnologies = this.profileTechnologyRepository.findByProfileId(profileId);
		Map<Long, String> technologyNames = technologyNames(profileTechnologies);

		List<Evaluation> kept = evaluate(profile, profileTechnologies, technologyNames, candidates(profile));

		List<List<Evaluation>> groups = group(kept);
		if (sort == JobSort.NEWEST) {
			// Só a ordem dos grupos muda; quem representa cada um continua o melhor
			groups.sort(Comparator.comparing(List::getFirst, ProfileJobScorer.NEWEST_FIRST));
		}
		int from = (int) Math.min((long) page * size, groups.size());
		int to = (int) Math.min((long) from + size, groups.size());
		List<ProfileJobMatchResponse> items = groups.subList(from, to)
			.stream()
			.map(ProfileJobSearch::toResponse)
			.toList();
		return PageResponse.from(new PageImpl<>(items, PageRequest.of(page, size), groups.size()));
	}

	/**
	 * Ids of the jobs that match the profile (same rules as {@link #search}, duplicates
	 * included) and were published since the given moment; a job without publication date
	 * counts by its sync date. Used by the open-job check to pick recent jobs of
	 * interest.
	 */
	@Transactional(readOnly = true)
	public Set<Long> matchingJobIds(Long profileId, LocalDateTime since) {
		Profile profile = this.profileQuery.getProfile(profileId);
		List<ProfileTechnology> profileTechnologies = this.profileTechnologyRepository.findByProfileId(profileId);
		Map<Long, String> technologyNames = technologyNames(profileTechnologies);
		Specification<Job> recent = (root, query, builder) -> builder.or(
				builder.greaterThanOrEqualTo(root.<LocalDateTime>get("publishedAt"), since),
				builder.and(builder.isNull(root.get("publishedAt")),
						builder.greaterThanOrEqualTo(root.<LocalDateTime>get("syncedAt"), since)));
		Set<Long> ids = new HashSet<>();
		for (Evaluation evaluation : evaluate(profile, profileTechnologies, technologyNames,
				candidates(profile).and(recent))) {
			ids.add(evaluation.job().getId());
		}
		return ids;
	}

	private List<Evaluation> evaluate(Profile profile, List<ProfileTechnology> profileTechnologies,
			Map<Long, String> technologyNames, Specification<Job> specification) {
		List<Job> candidates = this.jobRepository.findAll(specification);
		Map<Long, Set<Long>> jobTechnologies = jobTechnologies(candidates);
		List<Evaluation> kept = new ArrayList<>();
		for (Job job : candidates) {
			Set<Long> ids = jobTechnologies.getOrDefault(job.getId(), Set.of());
			Evaluation evaluation = ProfileJobScorer.evaluate(job, profile, profileTechnologies, ids, technologyNames);
			if (evaluation != null) {
				kept.add(evaluation);
			}
		}
		kept.sort(ProfileJobScorer.BEST_FIRST);
		return kept;
	}

	// Vagas ativas e filtros de atributo: "dado da vaga nulo OU igual ao do perfil"
	static Specification<Job> candidates(Profile profile) {
		Specification<Job> active = JobQuery.toSpecification(new JobListFilter(null, null, null, null, null, true));
		return active.and((root, query, builder) -> {
			List<Predicate> predicates = new ArrayList<>();
			Map<String, Object> filters = new LinkedHashMap<>();
			filters.put("level", profile.getLevel());
			filters.put("area", profile.getArea());
			filters.put("workMode", profile.getWorkMode());
			filters.put("contractType", profile.getContractType());
			filters.forEach((attribute, value) -> {
				if (value != null) {
					predicates.add(
							builder.or(builder.isNull(root.get(attribute)), builder.equal(root.get(attribute), value)));
				}
			});
			addTextFilter(predicates, root.<String>get("city"), profile.getCity(), builder);
			addTextFilter(predicates, root.<String>get("state"), profile.getState(), builder);
			if (profile.getMinSalary() != null) {
				Expression<Integer> salary = builder.coalesce(root.<Integer>get("salaryMax"),
						root.<Integer>get("salaryMin"));
				predicates.add(builder.or(builder.isNull(salary),
						builder.greaterThanOrEqualTo(salary, profile.getMinSalary())));
			}
			return builder.and(predicates.toArray(Predicate[]::new));
		});
	}

	private static void addTextFilter(List<Predicate> predicates, Expression<String> column, String value,
			CriteriaBuilder builder) {
		if (ProfileJobScorer.hasText(value)) {
			predicates.add(builder.or(builder.isNull(column),
					builder.equal(builder.lower(column), value.strip().toLowerCase(Locale.ROOT))));
		}
	}

	private Map<Long, String> technologyNames(List<ProfileTechnology> profileTechnologies) {
		List<Long> ids = profileTechnologies.stream().map(ProfileTechnology::getTechnologyId).toList();
		Map<Long, String> names = new HashMap<>();
		for (List<Long> chunk : chunks(ids)) {
			this.technologyRepository.findAllById(chunk)
				.forEach((Technology technology) -> names.put(technology.getId(), technology.getName()));
		}
		return names;
	}

	// jobId -> ids das tecnologias da vaga, lidas em blocos (não uma consulta por vaga)
	private Map<Long, Set<Long>> jobTechnologies(List<Job> candidates) {
		List<Long> jobIds = candidates.stream().map(Job::getId).toList();
		Map<Long, Set<Long>> result = new HashMap<>();
		for (List<Long> chunk : chunks(jobIds)) {
			for (JobTechnology link : this.jobTechnologyRepository.findByJobIdIn(chunk)) {
				result.computeIfAbsent(link.getJobId(), (id) -> new HashSet<>()).add(link.getTechnologyId());
			}
		}
		return result;
	}

	// A lista já vem ordenada: o primeiro de cada grupo é o melhor e a ordem dos grupos
	// se mantém
	private static List<List<Evaluation>> group(List<Evaluation> sorted) {
		Map<String, List<Evaluation>> groups = new LinkedHashMap<>();
		for (Evaluation evaluation : sorted) {
			groups.computeIfAbsent(groupKey(evaluation.job()), (key) -> new ArrayList<>()).add(evaluation);
		}
		return new ArrayList<>(groups.values());
	}

	private static String groupKey(Job job) {
		if (!ProfileJobScorer.hasText(job.getCompany())) {
			return "id:" + job.getId();
		}
		return "title:" + job.getTitle().strip().toLowerCase(Locale.ROOT) + "\u0000"
				+ job.getCompany().strip().toLowerCase(Locale.ROOT);
	}

	private static ProfileJobMatchResponse toResponse(List<Evaluation> group) {
		Evaluation best = group.get(0);
		List<Long> duplicateIds = group.stream().skip(1).map((evaluation) -> evaluation.job().getId()).toList();
		return new ProfileJobMatchResponse(JobResponse.from(best.job()), JobLinks.siteLink(best.job()), best.score(),
				best.technologiesKnown(), best.matchedPreferred(), best.matchedRequired(), best.unknownFields(),
				duplicateIds.size(), duplicateIds);
	}

	private static <T> List<List<T>> chunks(Collection<T> items) {
		List<T> all = new ArrayList<>(items);
		List<List<T>> chunks = new ArrayList<>();
		for (int start = 0; start < all.size(); start += CHUNK_SIZE) {
			chunks.add(all.subList(start, Math.min(start + CHUNK_SIZE, all.size())));
		}
		return chunks;
	}

}
