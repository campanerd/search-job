package br.com.searchjob.jobapplication.model;

import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Candidatura de um usuário a uma vaga. Guarda só os ids: o domínio não depende de
 * {@code user} nem de {@code job}. A data/hora vem de quem chama (nenhum relógio
 * escondido aqui).
 * <p>
 * Regra: {@code appliedAt} é preenchido na primeira vez que o status é
 * {@link ApplicationStatus#APPLIED} e nunca mais muda nem é apagado.
 */
@Entity
@Table(name = "job_application")
@IdClass(JobApplicationId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobApplication {

	@Id
	@Column(columnDefinition = "INTEGER")
	private Long userId;

	@Id
	@Column(columnDefinition = "INTEGER")
	private Long jobId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ApplicationStatus status;

	private LocalDateTime appliedAt;

	@Column(columnDefinition = "TEXT")
	private String notes;

	@Column(nullable = false)
	private LocalDateTime updatedAt;

	public JobApplication(Long userId, Long jobId, ApplicationStatus status, String notes, LocalDateTime now) {
		this.userId = userId;
		this.jobId = jobId;
		this.status = status;
		this.notes = notes;
		this.updatedAt = now;
		markAppliedIfFirstTime(now);
	}

	public void update(ApplicationStatus status, String notes, LocalDateTime now) {
		this.status = status;
		this.notes = notes;
		this.updatedAt = now;
		markAppliedIfFirstTime(now);
	}

	private void markAppliedIfFirstTime(LocalDateTime now) {
		if (this.status == ApplicationStatus.APPLIED && this.appliedAt == null) {
			this.appliedAt = now;
		}
	}

}
