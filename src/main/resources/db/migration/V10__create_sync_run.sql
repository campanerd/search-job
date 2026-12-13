-- Uma linha por execução do robô de sincronização numa fonte de vagas. source e status
-- ficam como texto (nome do valor do enum). Os contadores começam em 0 e são preenchidos
-- no fim da execução. overflow = 1 quando todas as vagas da página eram novas (pode ter
-- ficado vaga para trás). message guarda o aviso de estouro ou o motivo da falha.
CREATE TABLE sync_run (
      id                INTEGER PRIMARY KEY AUTOINCREMENT,
      source            VARCHAR(20) NOT NULL,
      status            VARCHAR(20) NOT NULL,
      started_at        TIMESTAMP NOT NULL,
      finished_at       TIMESTAMP,
      read_count        INTEGER NOT NULL DEFAULT 0,
      new_count         INTEGER NOT NULL DEFAULT 0,
      updated_count     INTEGER NOT NULL DEFAULT 0,
      deactivated_count INTEGER NOT NULL DEFAULT 0,
      overflow          INTEGER NOT NULL DEFAULT 0,
      message           TEXT
);

-- Para achar a execução mais recente (de uma fonte ou de todas) e listar o histórico.
CREATE INDEX idx_sync_run_started_at ON sync_run (started_at);
CREATE INDEX idx_sync_run_source ON sync_run (source);
