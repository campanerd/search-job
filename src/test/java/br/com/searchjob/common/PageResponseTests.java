package br.com.searchjob.common;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResponseTests {

	@Test
	void copiesTheItemsAndTheTotalsOfThePage() {
		PageImpl<String> page = new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 5);

		PageResponse<String> response = PageResponse.from(page);

		assertThat(response.items()).containsExactly("a", "b");
		assertThat(response.page()).isEqualTo(1);
		assertThat(response.size()).isEqualTo(2);
		assertThat(response.totalItems()).isEqualTo(5);
		assertThat(response.totalPages()).isEqualTo(3);
	}

	@Test
	void anEmptyPageHasNoItemsAndNoPages() {
		PageResponse<String> response = PageResponse.from(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

		assertThat(response.items()).isEmpty();
		assertThat(response.page()).isZero();
		assertThat(response.size()).isEqualTo(20);
		assertThat(response.totalItems()).isZero();
		assertThat(response.totalPages()).isZero();
	}

}
