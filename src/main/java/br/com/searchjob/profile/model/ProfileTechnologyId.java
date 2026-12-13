package br.com.searchjob.profile.model;

import java.io.Serializable;

/**
 * Chave composta da {@link ProfileTechnology}: a mesma tecnologia não entra duas vezes no
 * mesmo perfil.
 */
public record ProfileTechnologyId(Long profileId, Long technologyId) implements Serializable {

}
