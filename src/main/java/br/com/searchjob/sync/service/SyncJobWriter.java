package br.com.searchjob.sync.service;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.model.JobTechnologyId;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes one job (and its technologies) in one short transaction. It is a separate bean
 * so the transaction never covers a request to a source: the sync calls the source first,
 * with no transaction open, and only then calls this class.
 */
@Component
@RequiredArgsConstructor
public class SyncJobWriter {

	private static final Logger log = LoggerFactory.getLogger(SyncJobWriter.class);

	/** Size of the {@code technology.name} column. */
	private static final int MAX_TECHNOLOGY_NAME = 100;

	private final JobRepository jobRepository;

	private final TechnologyRepository technologyRepository;

	private final JobTechnologyRepository jobTechnologyRepository;

	/**
	 * Saves a job that does not exist yet, with the technologies the source gave. The
	 * caller checks {@code findBySourceAndExternalId} first (a duplicate key on SQLite is
	 * a {@code JpaSystemException}, which must not be caught).
	 */
	@Transactional
	public void saveNew(Job job, List<String> technologyNames) {
		Job saved = this.jobRepository.save(job);
		linkTechnologies(saved.getId(), technologyNames);
	}

	/**
	 * A known job was returned again: refreshes its sync date and open/closed situation
	 * and adds technologies it did not have yet.
	 * @return true if the job was active and became inactive
	 */
	@Transactional
	public boolean markSeen(Long jobId, LocalDateTime now, boolean active, List<String> technologyNames) {
		Job job = this.jobRepository.findById(jobId).orElseThrow();
		boolean deactivated = job.markSeen(now, active);
		this.jobRepository.save(job);
		linkTechnologies(jobId, technologyNames);
		return deactivated;
	}

	private void linkTechnologies(Long jobId, List<String> names) {
		if (names == null || names.isEmpty()) {
			return;
		}
		// Same name in different case counts once (the column ignores case)
		Map<String, String> distinct = new LinkedHashMap<>();
		for (String name : names) {
			if (name == null || name.isBlank()) {
				continue;
			}
			String trimmed = name.trim();
			if (trimmed.length() > MAX_TECHNOLOGY_NAME) {
				log.warn("Skipping a technology name longer than {} characters", MAX_TECHNOLOGY_NAME);
				continue;
			}
			distinct.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
		}
		for (String name : distinct.values()) {
			Technology technology = this.technologyRepository.findByNameIgnoreCase(name)
				.orElseGet(() -> this.technologyRepository.save(new Technology(name)));
			JobTechnologyId id = new JobTechnologyId(jobId, technology.getId());
			if (!this.jobTechnologyRepository.existsById(id)) {
				this.jobTechnologyRepository.save(new JobTechnology(jobId, technology.getId()));
			}
		}
	}

}
