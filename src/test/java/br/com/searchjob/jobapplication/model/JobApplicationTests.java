package br.com.searchjob.jobapplication.model;

import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class JobApplicationTests {

	private static final LocalDateTime T1 = LocalDateTime.of(2026, 12, 1, 9, 0);

	private static final LocalDateTime T2 = LocalDateTime.of(2026, 12, 2, 10, 0);

	private static final LocalDateTime T3 = LocalDateTime.of(2026, 12, 3, 11, 0);

	private static final LocalDateTime T4 = LocalDateTime.of(2026, 12, 4, 12, 0);

	@Test
	void bornSavedHasNoAppliedAt() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.SAVED, "note", T1);

		assertThat(application.getUserId()).isEqualTo(1L);
		assertThat(application.getJobId()).isEqualTo(2L);
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.SAVED);
		assertThat(application.getNotes()).isEqualTo("note");
		assertThat(application.getAppliedAt()).isNull();
		assertThat(application.getUpdatedAt()).isEqualTo(T1);
	}

	@Test
	void bornAppliedFillsAppliedAt() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.APPLIED, null, T1);

		assertThat(application.getAppliedAt()).isEqualTo(T1);
		assertThat(application.getUpdatedAt()).isEqualTo(T1);
	}

	@Test
	void changingFromSavedToAppliedFillsAppliedAt() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.SAVED, null, T1);

		application.update(ApplicationStatus.APPLIED, null, T2);

		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.APPLIED);
		assertThat(application.getAppliedAt()).isEqualTo(T2);
	}

	@Test
	void movingOnFromAppliedKeepsAppliedAt() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.SAVED, null, T1);
		application.update(ApplicationStatus.APPLIED, null, T2);

		application.update(ApplicationStatus.INTERVIEW, null, T3);

		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.INTERVIEW);
		assertThat(application.getAppliedAt()).isEqualTo(T2);
	}

	@Test
	void goingBackToAppliedDoesNotOverwriteAppliedAt() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.APPLIED, null, T1);
		application.update(ApplicationStatus.SAVED, null, T2);
		assertThat(application.getAppliedAt()).isEqualTo(T1);

		application.update(ApplicationStatus.APPLIED, null, T3);

		assertThat(application.getAppliedAt()).isEqualTo(T1);
	}

	@Test
	void updatingAppliedToAppliedKeepsAppliedAt() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.APPLIED, null, T1);

		application.update(ApplicationStatus.APPLIED, "again", T2);

		assertThat(application.getAppliedAt()).isEqualTo(T1);
	}

	@Test
	void updatedAtChangesOnEveryUpdate() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.SAVED, null, T1);

		application.update(ApplicationStatus.SAVED, "first", T2);
		assertThat(application.getUpdatedAt()).isEqualTo(T2);

		application.update(ApplicationStatus.DISCARDED, "second", T3);
		assertThat(application.getUpdatedAt()).isEqualTo(T3);

		application.update(ApplicationStatus.REJECTED, "third", T4);
		assertThat(application.getUpdatedAt()).isEqualTo(T4);
	}

	@Test
	void notesCanBeNullAndCanBeClearedByUpdate() {
		JobApplication application = new JobApplication(1L, 2L, ApplicationStatus.SAVED, null, T1);
		assertThat(application.getNotes()).isNull();

		application.update(ApplicationStatus.SAVED, "something", T2);
		assertThat(application.getNotes()).isEqualTo("something");

		application.update(ApplicationStatus.SAVED, null, T3);
		assertThat(application.getNotes()).isNull();
	}

}
