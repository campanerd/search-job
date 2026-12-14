package br.com.searchjob.user.repository;

import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.dto.UserSkillRequest;
import br.com.searchjob.user.dto.UserSkillResponse;
import br.com.searchjob.user.model.UserSkill;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class UserSkillCommand {

	private final UserSkillRepository repository;

	private final TechnologyRepository technologyRepository;

	private final UserQuery userQuery;

	private final UserSkillQuery query;

	/**
	 * Troca a lista inteira de habilidades do usuário. Só apaga o que saiu da lista, só
	 * muda o nível do que já existia e só insere o que entrou, para não apagar e
	 * reinserir o mesmo par (usuário, tecnologia) na mesma transação.
	 */
	@Transactional
	public List<UserSkillResponse> replaceUserSkills(Long userId, List<UserSkillRequest> items) {
		this.userQuery.getUser(userId);
		rejectRepeatedNames(items);

		Map<Long, UserSkillRequest> desired = new LinkedHashMap<>();
		for (UserSkillRequest item : items) {
			desired.put(findOrCreateTechnology(item.name().trim()).getId(), item);
		}

		Map<Long, UserSkill> existing = new LinkedHashMap<>();
		for (UserSkill skill : this.repository.findByUserId(userId)) {
			existing.put(skill.getTechnologyId(), skill);
		}
		this.repository.deleteAll(
				existing.values().stream().filter((skill) -> !desired.containsKey(skill.getTechnologyId())).toList());
		for (Map.Entry<Long, UserSkillRequest> entry : desired.entrySet()) {
			UserSkill skill = existing.get(entry.getKey());
			if (skill == null) {
				this.repository.save(new UserSkill(userId, entry.getKey(), entry.getValue().level()));
			}
			else {
				skill.changeLevel(entry.getValue().level());
			}
		}
		this.repository.flush();
		return this.query.listUserSkills(userId);
	}

	private Technology findOrCreateTechnology(String name) {
		return this.technologyRepository.findByNameIgnoreCase(name)
			.orElseGet(() -> this.technologyRepository.save(new Technology(name)));
	}

	private static void rejectRepeatedNames(List<UserSkillRequest> items) {
		Set<String> seen = new HashSet<>();
		for (UserSkillRequest item : items) {
			if (!seen.add(item.name().trim().toLowerCase(Locale.ROOT))) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"Technology " + item.name().trim() + " appears more than once");
			}
		}
	}

}
