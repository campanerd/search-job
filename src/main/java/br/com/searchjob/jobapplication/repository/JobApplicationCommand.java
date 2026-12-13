package br.com.searchjob.jobapplication.repository;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.jobapplication.dto.JobApplicationRequest;
import br.com.searchjob.jobapplication.dto.JobApplicationResponse;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.model.JobApplicationId;
import br.com.searchjob.user.repository.UserQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Component
@RequiredArgsConstructor
public class JobApplicationCommand {

	private final JobApplicationRepository repository;

	private final JobRepository jobRepository;

	private final UserQuery userQuery;

	private final Clock clock;

	/**
	 * Cria a candidatura ou atualiza a que já existe. É uma substituição completa: o
	 * status e as notas do pedido trocam os atuais (notas ausentes limpam as notas).
	 */
	@Transactional
	public JobApplicationResponse saveApplication(Long userId, Long jobId, JobApplicationRequest request) {
		this.userQuery.getUser(userId);
		Job job = this.jobRepository.findById(jobId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job " + jobId + " not found"));
		// Milissegundos, a precisão que o banco guarda: a resposta do PUT igual à do GET
		LocalDateTime now = LocalDateTime.now(this.clock).truncatedTo(ChronoUnit.MILLIS);
		JobApplication application = this.repository.findById(new JobApplicationId(userId, jobId)).map((existing) -> {
			existing.update(request.status(), request.notes(), now);
			return existing;
		}).orElseGet(() -> new JobApplication(userId, jobId, request.status(), request.notes(), now));
		return JobApplicationResponse.from(this.repository.saveAndFlush(application), job);
	}

	@Transactional
	public void deleteApplication(Long userId, Long jobId) {
		this.userQuery.getUser(userId);
		JobApplication application = this.repository.findById(new JobApplicationId(userId, jobId))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					"Application of user " + userId + " to job " + jobId + " not found"));
		this.repository.delete(application);
	}

}
