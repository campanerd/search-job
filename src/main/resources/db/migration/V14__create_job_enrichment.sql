-- Marca de que uma vaga ja passou por um enriquecimento de tecnologias, para nao repetir o
-- trabalho. method diz qual: TEXT (leitura da descricao, sem IA) ou AI (analise da IA).
-- Uma linha por vaga e metodo; technologies_found guarda quantas tecnologias a leitura ligou
-- a vaga (0 tambem e uma marca: a vaga foi lida e nada foi achado).
CREATE TABLE job_enrichment (
      job_id             INTEGER NOT NULL REFERENCES job (id),
      method             VARCHAR(10) NOT NULL,
      technologies_found INTEGER NOT NULL,
      created_at         TIMESTAMP NOT NULL,
      PRIMARY KEY (job_id, method)
);
