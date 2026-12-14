/**
 * Sincronização das vagas. A interface {@link br.com.searchjob.sync.JobSource} tem uma
 * implementação por fonte, e todas devolvem a mesma {@code Job}. O Meu Padrinho fica em
 * {@code sync/meupadrinho}; as outras fontes entram cada uma na sua pasta. O
 * {@code POST /sync} cria uma execução ({@code SyncRun}) por fonte e o trabalho roda em
 * segundo plano ({@code sync/service}): lê a primeira página de cada busca, grava só as
 * vagas novas e avisa quando pode ter ficado vaga para trás (estouro).
 */
package br.com.searchjob.sync;
