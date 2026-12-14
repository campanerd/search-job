package br.com.searchjob.ai.client;

/**
 * What the model answered: the text of the message and the name of the model that
 * produced it.
 */
public record AiResponse(String text, String model) {
}
