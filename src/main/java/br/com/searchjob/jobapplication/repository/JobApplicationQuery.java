package br.com.searchjob.jobapplication.repository;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.jobapplication.dto.JobApplicationResponse;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.user.repository.UserQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class JobApplicationQuery {

	private final JobApplicationRepository repository;

	private final JobRepository jobRepository;

	private final UserQuery userQuery;

	/**
	 * Candidaturas do usuário, da atualizada mais recentemente para a mais antiga (em
	 * empate, pelo id da vaga). Os títulos das vagas vêm numa única consulta.
	 */
	@Transactional(readOnly = true)
	public List<JobApplicationResponse> listApplications(Long userId, ApplicationStatus status) {
		this.userQuery.getUser(userId);
		List<JobApplication> applications = (status != null) ? this.repository.findByUserIdAndStatus(userId, status)
				: this.repository.findByUserId(userId);
		Map<Long, Job> jobs = this.jobRepository
			.findAllById(applications.stream().map(JobApplication::getJobId).toList())
			.stream()
			.collect(Collectors.toMap(Job::getId, Function.identity()));
		return applications.stream()
			.sorted(Comparator.comparing(JobApplication::getUpdatedAt)
				.reversed()
				.thenComparing(JobApplication::getJobId))
			.map((application) -> JobApplicationResponse.from(application, jobs.get(application.getJobId())))
			.toList();
	}

}
