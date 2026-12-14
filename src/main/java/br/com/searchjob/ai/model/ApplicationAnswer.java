package br.com.searchjob.ai.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A draft of the answer to a question of a company form, written for one user and one
 * job. {@code undeclaredClaims} is JSON text: what the draft says that the user did not
 * declare.
 */
@Entity
@Table(name = "application_answer")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApplicationAnswer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(columnDefinition = "INTEGER")
	private Long id;

	@Column(nullable = false, columnDefinition = "INTEGER", updatable = false)
	private Long userId;

	@Column(nullable = false, columnDefinition = "INTEGER", updatable = false)
	private Long jobId;

	@Column(nullable = false, columnDefinition = "TEXT", updatable = false)
	private String question;

	@Column(nullable = false, columnDefinition = "TEXT", updatable = false)
	private String answer;

	@Column(nullable = false, columnDefinition = "TEXT", updatable = false)
	private String undeclaredClaims;

	@Column(nullable = false, updatable = false)
	private LocalDateTime createdAt;

	public ApplicationAnswer(Long userId, Long jobId, String question, String answer, String undeclaredClaims,
			LocalDateTime createdAt) {
		this.userId = userId;
		this.jobId = jobId;
		this.question = question;
		this.answer = answer;
		this.undeclaredClaims = undeclaredClaims;
		this.createdAt = createdAt;
	}

}
