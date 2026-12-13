package br.com.searchjob.common;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Resposta paginada genérica, para qualquer API de lista que use {@link Page}.
 *
 * <p>
 * {@code page} começa em 0, {@code size} é o tamanho pedido da página (a última pode
 * trazer menos itens), {@code totalItems} é o total de itens que casam com o filtro (em
 * todas as páginas) e {@code totalPages} é o total de páginas (0 quando não há itens).
 * </p>
 */
// @formatter:off
public record PageResponse<T>(

		List<T> items,
		int page,
		int size,
		long totalItems,
		int totalPages

) {

	public static <T> PageResponse<T> from(Page<T> page) {
		return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}

}
// @formatter:on
