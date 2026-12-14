package br.com.searchjob.sync.itjobs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Envelope of {@code job/list.json} and {@code job/search.json}, as the public
 * documentation shows it. Only the fields we use are read. Contact data (company phone,
 * e-mail, address) is not declared here on purpose, so it is never even read.
 * <p>
 * Numbers that may come as text in the API ({@code id}, {@code workModel}) are read as
 * {@code String} and converted by the mapper.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record ItJobsResponse(@JsonProperty("total") Integer total, @JsonProperty("page") Integer page,
		@JsonProperty("limit") Integer limit, @JsonProperty("results") List<Item> results,
		@JsonProperty("error") Error error) {

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Item(@JsonProperty("id") String id, @JsonProperty("company") Company company,
			@JsonProperty("title") String title, @JsonProperty("body") String body,
			@JsonProperty("workModel") String workModel, @JsonProperty("contracts") List<Named> contracts,
			@JsonProperty("locations") List<Named> locations, @JsonProperty("publishedAt") String publishedAt,
			@JsonProperty("slug") String slug, @JsonProperty("url") String url) {

	}

	/** Only the name; the other company fields are contact data. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record Company(@JsonProperty("name") String name) {

	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Named(@JsonProperty("id") String id, @JsonProperty("name") String name) {

	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Error(@JsonProperty("message") String message) {

	}

}
