package br.com.searchjob.user.model;

import br.com.searchjob.user.enums.SkillLevel;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Tecnologia que um usuário diz conhecer, com o nível. Guarda só o id da tecnologia: este
 * domínio depende de {@code technology}, nunca o contrário.
 */
@Entity
@Table(name = "user_skill")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserSkill {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(columnDefinition = "INTEGER")
	private Long id;

	@Column(nullable = false, columnDefinition = "INTEGER", updatable = false)
	private Long userId;

	@Column(nullable = false, columnDefinition = "INTEGER", updatable = false)
	private Long technologyId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private SkillLevel level;

	@CreationTimestamp
	private LocalDateTime createdAt;

	public UserSkill(Long userId, Long technologyId, SkillLevel level) {
		this.userId = userId;
		this.technologyId = technologyId;
		this.level = level;
	}

	public void changeLevel(SkillLevel level) {
		this.level = level;
	}

}
