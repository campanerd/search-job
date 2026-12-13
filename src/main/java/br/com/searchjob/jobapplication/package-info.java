/**
 * Domínio JobApplication (candidatura): o que cada usuário fez com cada vaga (salvou, se
 * candidatou, entrevista, reprovado ou descartou). A entidade guarda só os ids do usuário
 * e da vaga. Só a camada de serviço ({@code repository/JobApplicationQuery} e
 * {@code JobApplicationCommand}) importa {@code user} e {@code job}, para checar se
 * existem e ler o título da vaga; {@code job} e {@code profile} nunca importam este
 * domínio. O {@code user} importa só o repositório daqui, para impedir apagar quem tem
 * candidaturas.
 */
package br.com.searchjob.jobapplication;
