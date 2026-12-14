package br.com.searchjob.ai.repository;

import br.com.searchjob.ai.model.ApplicationAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface ApplicationAnswerRepository extends JpaRepository<ApplicationAnswer, Long> {

	/** Newest first. */
	List<ApplicationAnswer> findByUserIdAndJobIdOrderByCreatedAtDescIdDesc(Long userId, Long jobId);

	Optional<ApplicationAnswer> findByIdAndUserIdAndJobId(Long id, Long userId, Long jobId);

	long countByUserIdAndJobId(Long userId, Long jobId);

	@Transactional
	void deleteByUserId(Long userId);

}
