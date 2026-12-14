package br.com.searchjob.ai.repository;

import br.com.searchjob.ai.model.JobAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobAnalysisRepository extends JpaRepository<JobAnalysis, Long> {

}
