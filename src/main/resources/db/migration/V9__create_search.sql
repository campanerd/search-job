-- Cada busca que o robô faz na fonte de vagas (um filtro por busca) e quando ela rodou pela
-- última vez. A fonte só entrega a primeira página, então não há "página em que parou".
-- query_key é a fonte mais o filtro já normalizados (ver SearchKeys): perfis com o mesmo
-- filtro dividem a mesma busca. last_run_at fica nulo até a busca rodar a primeira vez.
CREATE TABLE search (
      id          INTEGER PRIMARY KEY AUTOINCREMENT,
      query_key   VARCHAR(500) NOT NULL,
      last_run_at TIMESTAMP
);

CREATE UNIQUE INDEX uq_search_query_key ON search (query_key);
