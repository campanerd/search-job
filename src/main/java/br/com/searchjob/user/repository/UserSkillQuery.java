package br.com.searchjob.user.repository;

import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.dto.UserSkillResponse;
import br.com.searchjob.user.model.UserSkill;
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
public class UserSkillQuery {

	private final UserSkillRepository repository;

	private final TechnologyRepository technologyRepository;

	private final UserQuery userQuery;

	/**
	 * Habilidades do usuário ordenadas pelo nome da tecnologia (sem diferenciar
	 * maiúsculas).
	 */
	@Transactional(readOnly = true)
	public List<UserSkillResponse> listUserSkills(Long userId) {
		this.userQuery.getUser(userId);
		List<UserSkill> skills = this.repository.findByUserId(userId);
		Map<Long, Technology> technologies = this.technologyRepository
			.findAllById(skills.stream().map(UserSkill::getTechnologyId).toList())
			.stream()
			.collect(Collectors.toMap(Technology::getId, Function.identity()));
		return skills.stream()
			.map((skill) -> UserSkillResponse.from(skill, technologies.get(skill.getTechnologyId())))
			.sorted(Comparator.comparing(UserSkillResponse::name, String.CASE_INSENSITIVE_ORDER))
			.toList();
	}

}
