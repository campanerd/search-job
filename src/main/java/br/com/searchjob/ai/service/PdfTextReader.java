package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import jakarta.annotation.PreDestroy;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.InflaterInputStream;

/**
 * Reads the text of a PDF sent by a user, only in memory. The file is hostile until
 * proved otherwise: few pages, a limit for what the compressed parts expand to, a time
 * limit and at most two files at a time.
 */
@Component
class PdfTextReader {

	private static final Logger log = LoggerFactory.getLogger(PdfTextReader.class);

	static final int MAX_BYTES = 5 * 1024 * 1024;

	static final int MAX_PAGES = 10;

	static final long MAX_EXPANDED_BYTES = 60L * 1024 * 1024;

	private static final int MAX_NESTED_COMPRESSION = 3;

	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	private static final byte[] HEADER = "%PDF-".getBytes(StandardCharsets.US_ASCII);

	private static final byte[] STREAM = "stream".getBytes(StandardCharsets.US_ASCII);

	private final ExecutorService executor = new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS,
			new SynchronousQueue<>(), Thread.ofPlatform().daemon().name("pdf-reader-", 0).factory());

	String read(byte[] file) {
		if (file.length == 0) {
			throw AiException.badRequest("O arquivo está vazio.");
		}
		if (file.length > MAX_BYTES) {
			throw AiException.badRequest("O arquivo passa de 5 MB. Envie um PDF menor ou cole o texto.");
		}
		if (!startsWith(file, HEADER, 0)) {
			throw AiException.badRequest("O arquivo não é um PDF. Envie um PDF ou cole o texto.");
		}
		Future<String> text;
		try {
			text = this.executor.submit(() -> extract(file));
		}
		catch (RejectedExecutionException ex) {
			throw AiException.busy("Há outros currículos sendo lidos agora. Tente de novo em alguns segundos.");
		}
		try {
			return text.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
		}
		catch (TimeoutException ex) {
			text.cancel(true);
			throw unreadable();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw unreadable();
		}
		catch (ExecutionException ex) {
			if (ex.getCause() instanceof AiException known) {
				throw known;
			}
			// only the type: the message may bring text of the file
			log.warn("Could not read a PDF: {}", ex.getCause().getClass().getName());
			throw unreadable();
		}
	}

	private static String extract(byte[] file) throws IOException {
		if (expandsTooMuch(file, MAX_EXPANDED_BYTES)) {
			throw unreadable();
		}
		try (PDDocument document = Loader.loadPDF(file)) {
			if (document.getNumberOfPages() > MAX_PAGES) {
				throw AiException.unprocessable(
						"O PDF tem mais de " + MAX_PAGES + " páginas. Envie só o currículo, ou cole o texto.");
			}
			PDFTextStripper stripper = new PDFTextStripper();
			stripper.setSortByPosition(true);
			String text = stripper.getText(document);
			if (text.isBlank()) {
				throw AiException.unprocessable(
						"Não há texto neste PDF: ele parece ser uma imagem (escaneado). Cole o texto do currículo.");
			}
			return text;
		}
		catch (InvalidPasswordException ex) {
			throw AiException.unprocessable("O PDF está protegido por senha. Envie um sem senha, ou cole o texto.");
		}
	}

	/**
	 * Expands every compressed part of the file, throwing the result away, to refuse a
	 * small file that becomes gigabytes before the PDF library loads it in memory.
	 */
	static boolean expandsTooMuch(byte[] file, long limit) {
		long total = 0;
		byte[] buffer = new byte[64 * 1024];
		for (int i = 0; i < file.length - STREAM.length; i++) {
			if (file[i] != 's' || !startsWith(file, STREAM, i)) {
				continue;
			}
			int start = i + STREAM.length;
			while (start < file.length && (file[start] == '\r' || file[start] == '\n')) {
				start++;
			}
			// a compressed part may have another one inside
			for (int depth = 1; depth <= MAX_NESTED_COMPRESSION; depth++) {
				long expanded = expandedSize(file, start, depth, limit - total, buffer);
				total += expanded;
				if (total >= limit) {
					return true;
				}
				if (expanded == 0) {
					break;
				}
			}
			i = start - 1;
		}
		return false;
	}

	private static long expandedSize(byte[] file, int start, int depth, long limit, byte[] buffer) {
		long size = 0;
		InputStream in = new ByteArrayInputStream(file, start, file.length - start);
		for (int i = 0; i < depth; i++) {
			in = new InflaterInputStream(in);
		}
		try (InputStream expanded = in) {
			int read;
			while (size < limit && (read = expanded.read(buffer)) > 0) {
				size += read;
			}
		}
		catch (IOException ex) {
			// not compressed, or the end of the compressed part
		}
		return size;
	}

	private static boolean startsWith(byte[] file, byte[] prefix, int at) {
		if (file.length - at < prefix.length) {
			return false;
		}
		for (int i = 0; i < prefix.length; i++) {
			if (file[at + i] != prefix[i]) {
				return false;
			}
		}
		return true;
	}

	private static AiException unreadable() {
		return AiException.unprocessable("Não consegui ler este PDF. Gere o arquivo de novo, ou cole o texto.");
	}

	@PreDestroy
	void stop() {
		this.executor.shutdownNow();
	}

}
