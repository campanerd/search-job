package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.DeflaterOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** PDFs made here with invented data. */
public class PdfTextReaderTests {

	private final PdfTextReader reader = new PdfTextReader();

	@AfterEach
	void stop() {
		this.reader.stop();
	}

	@Test
	void readsTheTextOfEveryPage() throws IOException {
		String text = this.reader.read(pdf(null, "Ana Souza", "Java e Spring Boot"));

		assertThat(text).contains("Ana Souza").contains("Java e Spring Boot");
	}

	@Test
	void refusesWhatIsNotAPdf() {
		assertRefused(new byte[0], HttpStatus.BAD_REQUEST, "vazio");
		assertRefused("<html>".getBytes(StandardCharsets.UTF_8), HttpStatus.BAD_REQUEST, "não é um PDF");
		assertRefused(new byte[PdfTextReader.MAX_BYTES + 1], HttpStatus.BAD_REQUEST, "5 MB");
	}

	@Test
	void explainsAPdfItCannotUse() throws IOException {
		assertRefused(pdf(null, ""), HttpStatus.UNPROCESSABLE_ENTITY, "escaneado");
		assertRefused(pdf("secret", "Ana"), HttpStatus.UNPROCESSABLE_ENTITY, "protegido por senha");
		String[] pages = new String[PdfTextReader.MAX_PAGES + 1];
		Arrays.fill(pages, "Ana");
		assertRefused(pdf(null, pages), HttpStatus.UNPROCESSABLE_ENTITY, "mais de 10 páginas");
		assertRefused("%PDF-1.7\nbroken".getBytes(StandardCharsets.UTF_8), HttpStatus.UNPROCESSABLE_ENTITY,
				"Não consegui ler");
	}

	@Test
	void refusesASmallFileThatExpandsTooMuch() throws IOException {
		byte[] zeros = new byte[2 * 1024 * 1024];
		byte[] once = compress(zeros);
		byte[] twice = compress(compress(zeros));

		assertThat(PdfTextReader.expandsTooMuch(stream(once), 1024 * 1024)).isTrue();
		assertThat(PdfTextReader.expandsTooMuch(stream(twice), 1024 * 1024)).isTrue();
		assertThat(PdfTextReader.expandsTooMuch(stream(once), 4 * 1024 * 1024)).isFalse();
		assertThat(PdfTextReader.expandsTooMuch(stream("not compressed".getBytes(StandardCharsets.UTF_8)), 1024))
			.isFalse();
		// many streams add up
		byte[] two = (new String(stream(once), StandardCharsets.ISO_8859_1)
				+ new String(stream(once), StandardCharsets.ISO_8859_1))
			.getBytes(StandardCharsets.ISO_8859_1);
		assertThat(PdfTextReader.expandsTooMuch(two, 3 * 1024 * 1024)).isTrue();
	}

	private void assertRefused(byte[] file, HttpStatus status, String message) {
		assertThatExceptionOfType(AiException.class).isThrownBy(() -> this.reader.read(file))
			.satisfies((ex) -> assertThat(ex.getStatus()).isEqualTo(status))
			.withMessageContaining(message);
	}

	private static byte[] stream(byte[] content) {
		String start = "1 0 obj << /Filter /FlateDecode >> stream\r\n";
		return (start + new String(content, StandardCharsets.ISO_8859_1) + "\nendstream endobj\n")
			.getBytes(StandardCharsets.ISO_8859_1);
	}

	private static byte[] compress(byte[] content) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (DeflaterOutputStream deflater = new DeflaterOutputStream(out)) {
			deflater.write(content);
		}
		return out.toByteArray();
	}

	public static byte[] pdf(String password, String... pages) throws IOException {
		try (PDDocument document = new PDDocument()) {
			for (String text : pages) {
				PDPage page = new PDPage();
				document.addPage(page);
				if (text.isEmpty()) {
					continue;
				}
				try (PDPageContentStream content = new PDPageContentStream(document, page)) {
					content.beginText();
					content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
					content.newLineAtOffset(50, 700);
					content.showText(text);
					content.endText();
				}
			}
			if (password != null) {
				document.protect(new StandardProtectionPolicy("owner", password, new AccessPermission()));
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			document.save(out);
			return out.toByteArray();
		}
	}

}
