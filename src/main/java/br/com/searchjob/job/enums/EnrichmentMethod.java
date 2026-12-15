package br.com.searchjob.job.enums;

/**
 * How the technologies of a job were found when the source did not bring them: TEXT reads
 * the description looking for technologies that already exist, AI asks the model.
 */
public enum EnrichmentMethod {

	TEXT, AI

}
