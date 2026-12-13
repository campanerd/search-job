package br.com.searchjob.profile.repository;

import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.model.ProfileTechnologyId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface ProfileTechnologyRepository extends JpaRepository<ProfileTechnology, ProfileTechnologyId> {

	List<ProfileTechnology> findByProfileId(Long profileId);

	@Transactional
	void deleteByProfileId(Long profileId);

}
