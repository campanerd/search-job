package br.com.searchjob.ai.client;

/**
 * Sends one request to a language model. The HTTP implementation is
 * {@link OpenAiCompatibleClient}; the tests use a fake one, so no test calls a provider.
 * Failures come as {@link AiException}.
 */
public interface AiClient {

	AiResponse complete(AiRequest request);

}
