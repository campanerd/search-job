package br.com.searchjob.profile.model;

import br.com.searchjob.profile.enums.Requirement;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Tecnologia de um perfil. Guarda só o id da tecnologia: o {@code profile} depende de
 * {@code technology}, nunca o contrário. O {@code weight} só conta para
 * {@link Requirement#PREFERRED}.
 */
@Entity
@Table(name = "profile_technology")
@IdClass(ProfileTechnologyId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProfileTechnology {

	@Id
	@Column(columnDefinition = "INTEGER")
	private Long profileId;

	@Id
	@Column(columnDefinition = "INTEGER")
	private Long technologyId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Requirement requirement;

	@Column(nullable = false, columnDefinition = "INTEGER")
	private int weight;

	public ProfileTechnology(Long profileId, Long technologyId, Requirement requirement) {
		this(profileId, technologyId, requirement, 1);
	}

	public ProfileTechnology(Long profileId, Long technologyId, Requirement requirement, int weight) {
		this.profileId = profileId;
		this.technologyId = technologyId;
		this.requirement = requirement;
		this.weight = weight;
	}

}
