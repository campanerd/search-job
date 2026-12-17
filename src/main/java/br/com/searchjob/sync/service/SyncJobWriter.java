package br.com.searchjob.sync.service;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.model.JobTechnologyId;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.sync.JobDetails;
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
	 * caller checks {@code findBySourceAndExternalId} first (a duplicate key is a
	 * {@code DataIntegrityViolationException}, which must not be caught).
	 * @return the id of the new job
	 */
	@Transactional
	public Long saveNew(Job job, List<String> technologyNames) {
		Job saved = this.jobRepository.save(job);
		linkTechnologies(saved.getId(), technologyNames);
		return saved.getId();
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

	/**
	 * Saves what the detail of a job gave: the description and the fields it fills, and
	 * the technologies (not duplicated). Does nothing if the job was deleted meanwhile.
	 * @return true if the job still existed
	 */
	@Transactional
	public boolean applyDetails(Long jobId, JobDetails details) {
		Job job = this.jobRepository.findById(jobId).orElse(null);
		if (job == null) {
			return false;
		}
		job.applyDetails(details.description(), details.url(), details.city(), details.state(), details.contractType());
		this.jobRepository.save(job);
		linkTechnologies(jobId, details.technologies());
		return true;
	}

	/**
	 * The source confirmed the job is still open: refreshes its sync date (so the next
	 * check starts with the jobs confirmed the longest ago).
	 */
	@Transactional
	public void confirmOpen(Long jobId, LocalDateTime now) {
		this.jobRepository.findById(jobId).ifPresent((job) -> {
			job.markSeen(now, true);
			this.jobRepository.save(job);
		});
	}

	/**
	 * The source says the job is closed.
	 * @return true if the job was active and became inactive
	 */
	@Transactional
	public boolean closeJob(Long jobId) {
		Job job = this.jobRepository.findById(jobId).orElse(null);
		if (job == null) {
			return false;
		}
		boolean deactivated = job.close();
		this.jobRepository.save(job);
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
