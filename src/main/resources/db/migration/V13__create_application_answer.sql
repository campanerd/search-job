-- Rascunhos de resposta do assistente de IA: a pergunta do formulario da empresa e o texto
-- gerado, por usuario e vaga. undeclared_claims e um JSON (lista de textos): o que o rascunho
-- afirma e o usuario nao declarou (habilidades, tecnologias dos perfis ou texto "sobre mim").
CREATE TABLE application_answer (
      id                INTEGER PRIMARY KEY AUTOINCREMENT,
      user_id           INTEGER NOT NULL REFERENCES app_user (id),
      job_id            INTEGER NOT NULL REFERENCES job (id),
      question          TEXT NOT NULL,
      answer            TEXT NOT NULL,
      undeclared_claims TEXT NOT NULL,
      created_at        TIMESTAMP NOT NULL
);

-- O historico e sempre lido (e limitado) por usuario e vaga; o indice tambem serve para apagar
-- os rascunhos de um usuario
CREATE INDEX idx_application_answer_user_id_job_id ON application_answer (user_id, job_id);
