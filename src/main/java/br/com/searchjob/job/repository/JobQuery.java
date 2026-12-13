package br.com.searchjob.job.repository;

import br.com.searchjob.job.dto.JobDetailResponse;
import br.com.searchjob.job.dto.JobListFilter;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Consultas de vagas (só leitura). A lista aceita {@link JobListFilter} e é sempre
 * ordenada da mais nova para a mais antiga ({@code publishedAt} decrescente, vagas sem
 * data por último, desempate por {@code id} decrescente). Outras consultas de vagas (ex.:
 * busca por perfil) podem reaproveitar {@link #toSpecification(JobListFilter)} e
 * {@link #PUBLISHED_NEWEST_FIRST}.
 */
@Component
@RequiredArgsConstructor
public class JobQuery {

	/** Ordem fixa da lista: mais nova primeiro, sem data por último, depois id. */
	public static final Sort PUBLISHED_NEWEST_FIRST = Sort.by(Sort.Order.desc("publishedAt").nullsLast(),
			Sort.Order.desc("id"));

	private static final char LIKE_ESCAPE = '\\';

	private final JobRepository repository;

	private final JobTechnologyRepository jobTechnologyRepository;

	private final TechnologyRepository technologyRepository;

	/**
	 * Uma página de vagas que casam com o filtro. {@code page} começa em 0; quem chama
	 * valida {@code page >= 0} e {@code size >= 1}.
	 */
	@Transactional(readOnly = true)
	public Page<Job> listJobs(JobListFilter filter, int page, int size) {
		Pageable pageable = PageRequest.of(page, size, PUBLISHED_NEWEST_FIRST);
		return this.repository.findAll(toSpecification(filter), pageable);
	}

	@Transactional(readOnly = true)
	public Job getJob(Long id) {
		return this.repository.findById(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job " + id + " not found"));
	}

	/**
	 * Detalhe da vaga: tecnologias (nomes ordenados sem diferenciar maiúsculas) e link no
	 * site. Duas consultas, sem uma por tecnologia.
	 */
	@Transactional(readOnly = true)
	public JobDetailResponse getJobDetail(Long id) {
		Job job = getJob(id);
		List<Long> technologyIds = this.jobTechnologyRepository.findByJobId(id)
			.stream()
			.map(JobTechnology::getTechnologyId)
			.toList();
		List<String> names = this.technologyRepository.findAllById(technologyIds)
			.stream()
			.map(Technology::getName)
			.sorted(String.CASE_INSENSITIVE_ORDER)
			.toList();
		return JobDetailResponse.from(job, names);
	}

	/**
	 * Transforma o filtro em condições; o que está nulo (ou o título em branco) não gera
	 * condição. O título usa {@code LIKE} em minúsculas: no SQLite {@code lower()} só
	 * trata letras ASCII, então "AÇÃO" não casa com "ação".
	 */
	public static Specification<Job> toSpecification(JobListFilter filter) {
		return (root, query, builder) -> {
			List<Predicate> predicates = new ArrayList<>();
			predicates.add(builder.equal(root.get("active"), filter.active()));
			if (filter.level() != null) {
				predicates.add(builder.equal(root.get("level"), filter.level()));
			}
			if (filter.area() != null) {
				predicates.add(builder.equal(root.get("area"), filter.area()));
			}
			if (filter.workMode() != null) {
				predicates.add(builder.equal(root.get("workMode"), filter.workMode()));
			}
			if (filter.contractType() != null) {
				predicates.add(builder.equal(root.get("contractType"), filter.contractType()));
			}
			if (filter.title() != null && !filter.title().isBlank()) {
				String pattern = "%" + escapeLike(filter.title().strip().toLowerCase(Locale.ROOT)) + "%";
				predicates.add(builder.like(builder.lower(root.get("title")), pattern, LIKE_ESCAPE));
			}
			return builder.and(predicates.toArray(Predicate[]::new));
		};
	}

	// % e _ digitados pelo usuário valem como texto comum
	private static String escapeLike(String text) {
		return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
