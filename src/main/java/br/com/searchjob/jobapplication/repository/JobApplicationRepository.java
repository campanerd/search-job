package br.com.searchjob.jobapplication.repository;

import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.model.JobApplicationId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface JobApplicationRepository extends JpaRepository<JobApplication, JobApplicationId> {

	List<JobApplication> findByUserId(Long userId);

	List<JobApplication> findByUserIdAndStatus(Long userId, ApplicationStatus status);

	boolean existsByUserId(Long userId);

	/** Applications of any user in one of the situations (for example, the open ones). */
	List<JobApplication> findByStatusIn(Collection<ApplicationStatus> statuses);

}
