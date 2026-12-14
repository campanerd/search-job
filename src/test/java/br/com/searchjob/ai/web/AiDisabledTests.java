package br.com.searchjob.ai.web;

import br.com.searchjob.ai.AiTestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/** The default configuration: {@code ai.enabled} is false, even with a key. */
@SpringBootTest(properties = { "spring.datasource.url=jdbc:sqlite::memory:", "ai.api-key=test-key-123" })
@AutoConfigureMockMvc
@Import(AiTestConfiguration.class)
class AiDisabledTests extends AiUnavailableTestSupport {

}
