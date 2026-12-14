package br.com.searchjob.ai.web;

import br.com.searchjob.ai.AiTestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/** The AI is turned on but there is no key (the variable AI_API_KEY is not set). */
@SpringBootTest(properties = { "spring.datasource.url=jdbc:sqlite::memory:", "ai.enabled=true", "ai.api-key=" })
@AutoConfigureMockMvc
@Import(AiTestConfiguration.class)
class AiWithoutKeyTests extends AiUnavailableTestSupport {

}
