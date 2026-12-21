<div align="center">

<img src="docs/images/logo.svg" alt="Logo do rumo: uma bússola com a agulha amarela e coral" width="96" />

# rumo

**Cadastre o que você procura e veja só as vagas de TI que combinam com você, da que mais encaixa para a que menos.**

Uma API em Spring Boot que baixa vagas de várias fontes, guarda tudo no seu banco e dá uma nota de encaixe para cada vaga, de acordo com o seu perfil.

[![CI](https://github.com/campanerd/search-job/actions/workflows/ci.yml/badge.svg)](https://github.com/campanerd/search-job/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Java](https://img.shields.io/badge/Java-26-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)

[Front-end](https://github.com/campanerd/search-job-web) ·
[Issues](https://github.com/campanerd/search-job/issues) ·
[Reportar um problema](https://github.com/campanerd/search-job/issues/new)

<br />

<img src="docs/images/tela-vagas.jpg" alt="Vagas ordenadas pelo encaixe com o perfil, com os detalhes da vaga ao lado" width="720" />

</div>

---

## Sumário

- [Visão geral](#visão-geral)
- [Como surgiu](#como-surgiu)
- [Funcionalidades](#funcionalidades)
- [Telas](#telas)
- [Stack](#stack)
- [Arquitetura](#arquitetura)
  - [Estrutura de pastas](#estrutura-de-pastas)
  - [Camadas e dependências](#camadas-e-dependências)
  - [Modelo de dados](#modelo-de-dados)
  - [Fontes de vagas](#fontes-de-vagas)
- [Primeiros passos](#primeiros-passos)
- [Próximos passos](#próximos-passos)
- [Licença](#licença)

---

## Visão geral

O rumo responde a uma pergunta: **"entre tantas vagas de TI, quais valem o meu tempo?"**.

Você cria um **perfil de busca** (nível, área, modalidade, contrato, cidade, salário mínimo e as tecnologias que contam) e o sistema
traz as vagas das fontes ligadas, guarda tudo no banco e dá a cada vaga uma **nota de encaixe de 0 a 100**. Quem não tem uma
tecnologia obrigatória, ou tem uma que você quer evitar, sai da lista. O resto aparece do melhor encaixe para o pior.

| Princípio                      | Como é aplicado                                                                                                       |
| ------------------------------ | --------------------------------------------------------------------------------------------------------------------- |
| **As vagas ficam com você**    | As vagas são baixadas para o seu banco; a busca e a nota rodam ali, sem depender de uma consulta nova a cada tela.    |
| **Várias fontes, um só modelo** | Cada fonte vira uma implementação de `JobSource` e todas gravam na mesma tabela `job`.                              |
| **Nota explicável**            | Obrigatória elimina, evitar elimina, desejável soma o peso que você deu; nada de nota sem motivo.                     |
| **IA opcional e com limite**   | A IA vem desligada, só afirma o que está nas suas habilidades e tem limite de chamadas por dia.                       |
| **Segredos fora do código**    | Chaves e senhas vêm só de variáveis de ambiente; o repositório não guarda nenhuma.                                    |

## Como surgiu

O rumo é um **projeto de estudo**. Eu queria cadastrar perfis de busca e filtrar vagas de emprego de TI, com foco em vagas de
**Java júnior** no Brasil e em Portugal, sem ficar abrindo uma lista de vagas atrás da outra.

A ideia foi crescendo por etapas: primeiro um cadastro de perfis, depois o banco de vagas, as tecnologias de cada vaga, a nota de
encaixe, as candidaturas, a IA para ler as vagas e, por fim, o login, para que cada pessoa tenha os seus próprios dados.

Desde o começo, algumas decisões guiaram o desenho:

| Decisão                           | Por quê                                                                                                       |
| --------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| **Um banco de vagas próprio**     | Filtrar e dar nota fica rápido e não depende de a fonte permitir esse tipo de busca.                          |
| **Uma interface para as fontes**  | Fonte nova entra como mais uma implementação de `JobSource` e um valor no enum `Source`, sem migração.        |
| **Organização por domínio**       | Cada assunto (`job`, `profile`, `user`...) tem as suas camadas; o código de uma área fica junto.              |
| **Testes contra um Postgres real** | Os testes sobem o Postgres 17 com Testcontainers, o mesmo banco do uso normal, e não um banco de mentira.    |

## Funcionalidades

<details open>
<summary><strong>Perfis de busca</strong></summary>

- Vários perfis por pessoa, com nome único por pessoa (sem diferenciar maiúsculas).
- Filtros: **nível** (de estágio a coordenação), **área**, **modalidade** (remoto, híbrido, presencial), **contrato** (CLT ou PJ),
  cidade, estado e salário mínimo.
- **Tecnologias** de três tipos: _obrigatória_ (a vaga que não tem sai), _evitar_ (a vaga que tem sai) e _desejável_ (soma o peso
  de 1 a 10 que você escolher).
- Um campo de texto livre com o que você procura, que a IA lê para sugerir filtros e tecnologias.

</details>

<details open>
<summary><strong>Vagas e nota de encaixe</strong></summary>

- Lista de vagas por perfil, da maior nota para a menor; em empate, vem primeiro quem tem as tecnologias conhecidas e a mais recente.
- Filtros por título, nível e modalidade, e paginação com tamanho limitado.
- Vaga com um dado desconhecido não é eliminada por isso: a resposta diz quais campos ficaram sem informação.
- Cada vaga mostra quais tecnologias do perfil ela cumpre e quais faltam.

</details>

<details open>
<summary><strong>Candidaturas</strong></summary>

- Estados: **salva**, **candidatei**, **entrevista**, **recusada** e **descartada**, com anotações.
- Um quadro por situação, com o que pede atenção em destaque (entrevista marcada, vaga salva sem candidatura).

</details>

<details open>
<summary><strong>Habilidades e IA</strong></summary>

- Suas habilidades, cada uma com um nível: estudando, básico, intermediário ou avançado.
- **Analisar uma vaga**: a IA lista os requisitos da vaga e compara com as suas habilidades.
- **Rascunhar respostas** de formulários de candidatura, usando só o que está no seu perfil e nas suas habilidades.
- **Sugerir o perfil** a partir de um texto livre e **ligar tecnologias** às vagas que vieram sem elas.
- Cliente compatível com a API de chat da OpenAI, desligado por padrão, com limite diário de chamadas e de tamanho de texto.

</details>

<details open>
<summary><strong>Sincronização de vagas</strong></summary>

- `POST /sync` busca as vagas novas, para um perfil ou para todos, e responde na hora enquanto trabalha em segundo plano.
- Cada rodada é registrada (`sync_run`), com o que entrou e o que falhou, e pode ser consultada em `/sync/runs`.
- `POST /sync/verify` confere se as vagas de interesse continuam abertas.
- Agendamento diário opcional (`sync.schedule.enabled`), com o horário em formato cron.
- Cada fonte tem os seus limites: intervalo entre chamadas, número de páginas, tentativas e espera quando a fonte pede calma.

</details>

<details open>
<summary><strong>Login e segurança</strong></summary>

- Cadastro e login com **e-mail e senha** (BCrypt), **token de acesso** (JWT de 15 minutos) e **token de renovação** em cookie
  `HttpOnly` e `SameSite=Strict`, com rotação a cada uso e revogação da sessão inteira se um token já usado reaparecer.
- A mesma resposta para e-mail desconhecido e senha errada, limite de tentativas por IP e por conta, e cabeçalhos de segurança.
- `POST /sync` exige um token de serviço (`X-Sync-Token`), pensado para um agendador externo.

</details>

## Telas

O front-end fica em [outro repositório](https://github.com/campanerd/search-job-web). Os prints abaixo usam dados fictícios.

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/images/tela-hoje.jpg" alt="Tela Hoje: resumo, vagas novas e o que pede atenção" width="440" /><br />
      <sub><b>Hoje</b>: o resumo do dia, as vagas novas para você e o que pede atenção.</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/images/tela-candidaturas.jpg" alt="Quadro de candidaturas por situação" width="440" /><br />
      <sub><b>Candidaturas</b>: do que você salvou até a entrevista, com anotações.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/images/tela-perfis.jpg" alt="Tela de perfis com filtros e tecnologias" width="440" /><br />
      <sub><b>Perfis</b>: cada perfil é uma busca, com filtros e as tecnologias que contam na nota.</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/images/tela-eu.jpg" alt="Tela Eu com as habilidades e o nível de cada uma" width="440" /><br />
      <sub><b>Eu</b>: o que você sabe fazer; a IA usa isto para comparar requisitos.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" colspan="2">
      <img src="docs/images/tela-vagas-noturno.jpg" alt="Tela de vagas no modo noturno" width="440" /><br />
      <sub><b>Modo noturno</b>: o app acompanha o tema do aparelho.</sub>
    </td>
  </tr>
</table>

## Stack

| Camada       | Tecnologia                                                                              |
| ------------ | --------------------------------------------------------------------------------------- |
| Linguagem    | Java 26                                                                                 |
| Framework    | Spring Boot 4.2 (Web, Validation, Data JPA, Security, OAuth2 Resource Server)           |
| Banco        | PostgreSQL 17, migrações com Flyway, JPA/Hibernate com `ddl-auto: validate`             |
| JSON         | Jackson 3 (`tools.jackson`)                                                             |
| Login        | JWT (HS256) com Nimbus JOSE, BCrypt, cookie de renovação                                |
| Documentação | springdoc-openapi (Swagger UI) e uma coleção do [Bruno](https://www.usebruno.com/)      |
| Testes       | JUnit 5, MockMvc e Testcontainers (Postgres 17); mais de 1.200 testes                   |
| Qualidade    | Spring Java Format, CodeQL, Dependabot e CI no GitHub Actions                           |

## Arquitetura

### Estrutura de pastas

Organização **por domínio** (_package by feature_), em `br.com.searchjob`:

```text
src/main/java/br/com/searchjob/
├── auth/            cadastro, login, tokens, limite de tentativas e regras de segurança
├── user/            pessoas e suas habilidades
├── profile/         perfis de busca, tecnologias do perfil e a nota de encaixe
├── job/             vagas, tecnologias das vagas e links
├── technology/      catálogo de tecnologias (usado por job e profile)
├── jobapplication/  candidaturas
├── ai/              cliente de IA, análise de vagas, respostas e sugestão de perfil
├── sync/            sincronização: JobSource e um cliente por fonte, rodadas, agendamento
├── health/          GET /health
├── common/          utilitários compartilhados
└── config/          OpenAPI e configurações gerais
```

Dentro de cada domínio: `web` (controllers), `dto`, `model` (entidades), `enums`, `repository` e `service`, só quando há código.
As migrações ficam em `src/main/resources/db/migration` e o desenho completo do banco, em [`docs/db/schema.dbml`](docs/db/schema.dbml).

### Camadas e dependências

```text
web  →  service  →  repository  →  banco
 │         │
 └── dto ──┴── model
```

- Controllers só falam com serviços e DTOs; entidades não saem da API.
- `job` e `profile` dependem de `technology`, **nunca o contrário**.
- Cada fonte de vagas fica no próprio subpacote de `sync` e só conhece o `JobSource` e o modelo `Job`.

### Modelo de dados

```mermaid
erDiagram
    app_user ||--o{ profile : tem
    app_user ||--o{ refresh_token : sessoes
    app_user ||--o{ user_skill : habilidades
    app_user ||--o{ job_application : candidaturas
    profile ||--o{ profile_technology : tecnologias
    technology ||--o{ profile_technology : usada_em
    technology ||--o{ user_skill : usada_em
    technology ||--o{ job_technology : usada_em
    job ||--o{ job_technology : pede
    job ||--o{ job_application : alvo
    job ||--o| job_analysis : analise
    job_application ||--o{ application_answer : respostas
```

O desenho completo, com todas as colunas e os enums, está em [`docs/db/schema.dbml`](docs/db/schema.dbml) e pode ser aberto no
[dbdiagram](https://dbdiagram.io/).

### Fontes de vagas

Cada fonte implementa `JobSource` e grava na mesma tabela `job`, identificada por `source` + `external_id`. O que uma fonte não
traz fica nulo. Todas vêm **desligadas** e se ligam por configuração (`sync.<fonte>.enabled=true`).

| Fonte                                                                  | Valor em `Source` | Observações                                                            |
| ---------------------------------------------------------------------- | ----------------- | ---------------------------------------------------------------------- |
| [Meu Padrinho](https://meupadrinho.com.br)                             | `MEU_PADRINHO`    | Agregador de vagas de TI, com nível, área e modalidade.                |
| [API BR](https://apibr.com/ui/vagas/)                                  | `API_BR`          | Agregador de repositórios de vagas do GitHub (inclui o `backend-pt`).  |
| [freehire](https://freehire.me)                                        | `FREEHIRE`        | Vagas de Portugal e do Brasil, com leitura aberta.                     |
| [Himalayas](https://himalayas.app)                                     | `HIMALAYAS`       | Vagas remotas, filtradas por país.                                     |
| [ITJobs.pt](https://www.itjobs.pt)                                     | `ITJOBS`          | Vagas de Portugal; exige uma chave (`ITJOBS_API_KEY`).                 |

Antes de ligar uma fonte, confira os termos de uso dela e respeite os limites configurados.

## Primeiros passos

Você precisa de **Java 26**, **Maven**, **Docker** (para o Postgres) e, para o front-end, **Node.js**.

### Rodar o back-end

```bash
# 1. Postgres local (porta 5440, para não colidir com um Postgres instalado na máquina)
docker compose up -d

# 2. API em http://127.0.0.1:8765
mvn spring-boot:run
```

Sem configurar nada, o app usa um banco vazio e uma chave de login aleatória por execução (os logins caem quando ele reinicia).
Para que tudo fique estável, defina as variáveis de ambiente:

| Variável         | Para quê                                                                                     |
| ---------------- | -------------------------------------------------------------------------------------------- |
| `JWT_SECRET`     | Chave que assina os tokens de acesso (obrigatória no perfil `prod`; pelo menos 32 bytes).    |
| `SYNC_TOKEN`     | Token do cabeçalho `X-Sync-Token` de `POST /sync` (pelo menos 32 caracteres).                |
| `AI_API_KEY`     | Chave do serviço de IA (só se `ai.enabled=true`).                                            |
| `ITJOBS_API_KEY` | Chave do ITJobs.pt (só se a fonte estiver ligada).                                           |

Nunca coloque chaves ou senhas no código nem no Git.

### Rodar o front-end

```bash
git clone https://github.com/campanerd/search-job-web.git
cd search-job-web
npm install
npm run dev    # http://127.0.0.1:5173, com as chamadas /api indo para o back na porta 8765
```

### Documentação da API

- **Swagger UI**: <http://127.0.0.1:8765/swagger-ui.html> (e o JSON em `/v3/api-docs`).
- **Bruno**: abra a pasta [`bruno/`](bruno) no Bruno e escolha o ambiente `local`. A pasta `Auth` roda primeiro e guarda o token.

### Testes e formato

```bash
mvn -B -ntp verify                 # todos os testes (precisa do Docker, por causa do Testcontainers)
mvn spring-javaformat:validate     # confere o formato (Spring Java Format)
mvn spring-javaformat:apply        # corrige o formato
```

## Próximos passos

- [ ] Cada pessoa ver só os próprios dados ([#92](https://github.com/campanerd/search-job/issues/92)).
- [ ] "Esqueci minha senha" ([#94](https://github.com/campanerd/search-job/issues/94)).
- [ ] Entrar com o Google ([#95](https://github.com/campanerd/search-job/issues/95)).
- [ ] Hospedagem (Dockerfile e perfil `prod`) e um agendador externo para a busca diária.

## Licença

Distribuído sob a licença [MIT](LICENSE).
