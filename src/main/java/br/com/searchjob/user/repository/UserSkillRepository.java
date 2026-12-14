package br.com.searchjob.user.repository;

import br.com.searchjob.user.model.UserSkill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface UserSkillRepository extends JpaRepository<UserSkill, Long> {

	List<UserSkill> findByUserId(Long userId);

	@Transactional
	void deleteByUserId(Long userId);

}
