/**
 * Sincronização das vagas. A interface {@link br.com.searchjob.sync.JobSource} tem uma
 * implementação por fonte, e todas devolvem a mesma {@code Job}. O Meu Padrinho fica em
 * {@code sync/meupadrinho}; a API BR e a de Portugal virão depois, cada uma na sua pasta.
 * Hoje as fontes só leem as vagas; gravar no banco fica para um PR futuro.
 */
package br.com.searchjob.sync;
