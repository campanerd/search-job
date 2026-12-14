package br.com.searchjob.sync.service;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileJobSearch;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.sync.SyncProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Chooses the jobs the open-job check asks a source about: the active jobs of that source
 * that are "of interest". They are, first, the jobs somebody saved, applied to or is
 * interviewing for (any user) and, then, the jobs published in the last
 * {@code sync.verify.recent-days} days that match some profile (the same rules as the job
 * search of the profile, see {@link ProfileJobSearch}).
 * <p>
 * Inside each group the job confirmed the longest ago comes first (a confirmation
 * refreshes {@code syncedAt}), so a run that is cut by the limit does not ask about the
 * same jobs every time. The result has at most the given limit.
 */
@Component
@RequiredArgsConstructor
public class OpenJobPicker {

	private static final Logger log = LoggerFactory.getLogger(OpenJobPicker.class);

	/**
	 * SQLite limits the variables of a query (about 999): ids go in blocks of this size.
	 */
	static final int BLOCK_SIZE = 500;

	/** A closed application (rejected, discarded) is no reason to keep checking a job. */
	static final List<ApplicationStatus> WATCHED = List.of(ApplicationStatus.SAVED, ApplicationStatus.APPLIED,
			ApplicationStatus.INTERVIEW);

	private static final Comparator<Job> LEAST_RECENTLY_CONFIRMED = Comparator.comparing(Job::getSyncedAt)
		.thenComparing(Job::getId);

	private final JobApplicationRepository applicationRepository;

	private final ProfileRepository profileRepository;

	private final ProfileJobSearch profileJobSearch;

	private final JobRepository jobRepository;

	private final SyncProperties properties;

	private final Clock clock;

	public List<Job> pick(Source source, int limit) {
		Set<Long> applicationIds = new LinkedHashSet<>();
		for (JobApplication application : this.applicationRepository.findByStatusIn(WATCHED)) {
			applicationIds.add(application.getJobId());
		}
		List<Job> picked = new ArrayList<>(
				activeJobsOf(source, applicationIds).stream().sorted(LEAST_RECENTLY_CONFIRMED).limit(limit).toList());
		if (picked.size() >= limit) {
			return picked;
		}
		LocalDateTime since = LocalDateTime.now(this.clock).minusDays(this.properties.verify().recentDays());
		Set<Long> recentIds = new LinkedHashSet<>();
		for (Profile profile : this.profileRepository.findAll()) {
			recentIds.addAll(this.profileJobSearch.matchingJobIds(profile.getId(), since));
		}
		recentIds.removeAll(applicationIds);
		activeJobsOf(source, recentIds).stream()
			.sorted(LEAST_RECENTLY_CONFIRMED)
			.limit(limit - picked.size())
			.forEach(picked::add);
		log.debug("Open-job check on {}: {} job(s) picked", source, picked.size());
		return picked;
	}

	private List<Job> activeJobsOf(Source source, Set<Long> ids) {
		List<Long> all = new ArrayList<>(ids);
		List<Job> jobs = new ArrayList<>();
		for (int start = 0; start < all.size(); start += BLOCK_SIZE) {
			List<Long> block = all.subList(start, Math.min(start + BLOCK_SIZE, all.size()));
			for (Job job : this.jobRepository.findAllById(block)) {
				if (job.getSource() == source && job.isActive()) {
					jobs.add(job);
				}
			}
		}
		return jobs;
	}

}
