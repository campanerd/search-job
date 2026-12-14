-- Resultado da analise de requisitos de uma vaga pela IA, guardado para nao gastar a cota duas
-- vezes com a mesma vaga. Uma linha por vaga (a chave primaria e o job_id); uma nova analise
-- da mesma vaga substitui a antiga. requirements e um JSON (lista de name, kind, required).
CREATE TABLE job_analysis (
      job_id       INTEGER PRIMARY KEY REFERENCES job (id),
      requirements TEXT NOT NULL,
      model        VARCHAR(100) NOT NULL,
      created_at   TIMESTAMP NOT NULL
);
