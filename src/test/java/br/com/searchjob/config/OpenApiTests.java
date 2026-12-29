package br.com.searchjob.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OpenApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void servesOpenApiDescriptionWithDocumentedProfileEndpoints() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.info.title").value("search-job API"))
			.andExpect(jsonPath("$.paths['/profiles'].post.responses['201']").exists())
			.andExpect(jsonPath("$.paths['/profiles/{id}'].get.responses['404']").exists())
			.andExpect(jsonPath("$.paths['/profiles/{id}'].delete.responses['204']").exists());
	}

	@Test
	void namesTheOperationsAndTagsThatBecomeTheBrunoRequestsAndFolders() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/health'].get.tags[0]").value("Health"))
			.andExpect(jsonPath("$.paths['/health'].get.summary").value("Health check"))
			.andExpect(jsonPath("$.paths['/users/me'].get.tags[0]").value("Users"))
			.andExpect(jsonPath("$.paths['/users/me'].get.summary").value("Get current user"))
			.andExpect(jsonPath("$.paths['/users/me'].put.summary").value("Update current user"))
			.andExpect(jsonPath("$.paths['/users/me'].delete.summary").value("Delete current user"))
			.andExpect(jsonPath("$.paths['/users/me'].delete.responses['409']").exists())
			.andExpect(jsonPath("$.paths['/users']").doesNotExist())
			.andExpect(jsonPath("$.paths['/users/{id}']").doesNotExist())
			.andExpect(jsonPath("$.paths['/profiles'].post.tags[0]").value("Profiles"))
			.andExpect(jsonPath("$.paths['/profiles'].post.summary").value("Create profile"))
			.andExpect(jsonPath("$.paths['/profiles'].get.summary").value("List profiles"))
			.andExpect(jsonPath("$.paths['/profiles/{id}'].get.summary").value("Get profile by id"))
			.andExpect(jsonPath("$.paths['/profiles/{id}'].put.summary").value("Update profile"))
			.andExpect(jsonPath("$.paths['/profiles/{id}'].delete.summary").value("Delete profile"))
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].get.tags[0]").value("Profiles"))
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].get.summary")
				.value("Get profile technologies"))
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].get.responses['404']").exists())
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].put.tags[0]").value("Profiles"))
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].put.summary")
				.value("Replace profile technologies"))
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].put.responses['400']").exists())
			.andExpect(jsonPath("$.paths['/profiles/{profileId}/technologies'].put.responses['404']").exists());
	}

	@Test
	void documentsTheUserSkillApis() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/users/me/skills'].get.tags[0]").value("Users"))
			.andExpect(jsonPath("$.paths['/users/me/skills'].get.summary").value("Get user skills"))
			.andExpect(jsonPath("$.paths['/users/me/skills'].put.tags[0]").value("Users"))
			.andExpect(jsonPath("$.paths['/users/me/skills'].put.summary").value("Replace user skills"))
			.andExpect(jsonPath("$.paths['/users/me/skills'].put.responses['400']").exists());
	}

	@Test
	void documentsTheSyncApis() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/sync'].post.tags[0]").value("Sync"))
			.andExpect(jsonPath("$.paths['/sync'].post.summary").value("Start sync"))
			.andExpect(jsonPath("$.paths['/sync'].post.responses['202']").exists())
			.andExpect(jsonPath("$.paths['/sync'].post.responses['404']").exists())
			.andExpect(jsonPath("$.paths['/sync'].post.responses['409']").exists())
			.andExpect(jsonPath("$.paths['/sync/runs'].get.summary").value("List sync runs"))
			.andExpect(jsonPath("$.paths['/sync/runs/{id}'].get.summary").value("Get sync run by id"))
			.andExpect(jsonPath("$.paths['/sync/runs/{id}'].get.responses['404']").exists());
	}

	@Test
	void servesSwaggerUi() throws Exception {
		this.mockMvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
		this.mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
	}

}
