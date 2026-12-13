package br.com.searchjob.jobapplication.model;

import java.io.Serializable;

/**
 * Chave composta da {@link JobApplication}: um usuário tem uma única candidatura por
 * vaga.
 */
public record JobApplicationId(Long userId, Long jobId) implements Serializable {

}
