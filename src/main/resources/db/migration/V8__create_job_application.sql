-- O que cada usuário fez com cada vaga. Uma linha por usuário e vaga. O status fica como
-- texto (nome do valor do enum). applied_at é preenchido na primeira vez que o status
-- vira APPLIED e não muda mais.
CREATE TABLE job_application (
      user_id    INTEGER NOT NULL REFERENCES app_user (id),
      job_id     INTEGER NOT NULL REFERENCES job (id),
      status     VARCHAR(20) NOT NULL,
      applied_at TIMESTAMP,
      notes      TEXT,
      updated_at TIMESTAMP NOT NULL,
      PRIMARY KEY (user_id, job_id)
);

-- A chave primária já serve para listar as candidaturas de um usuário; este índice serve
-- para filtrar por status.
CREATE INDEX idx_job_application_status ON job_application (status);
