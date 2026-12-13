-- Tecnologias que o perfil exige (REQUIRED), prefere (PREFERRED, soma o weight) ou quer
-- evitar (AVOID). O requirement fica como texto (nome do valor do enum).
CREATE TABLE profile_technology (
      profile_id    INTEGER NOT NULL REFERENCES profile (id),
      technology_id INTEGER NOT NULL REFERENCES technology (id),
      requirement   VARCHAR(20) NOT NULL,
      weight        INTEGER NOT NULL DEFAULT 1,
      PRIMARY KEY (profile_id, technology_id)
);

-- A chave primária já serve para listar as tecnologias de um perfil; este índice serve para
-- achar os perfis de uma tecnologia.
CREATE INDEX idx_profile_technology_technology_id ON profile_technology (technology_id);
