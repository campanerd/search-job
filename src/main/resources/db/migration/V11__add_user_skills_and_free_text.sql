-- Texto livre do usuário (conhecimentos extras e experiência) e do perfil (o que ele procura).
-- Os dois são opcionais; os limites de tamanho (4000 caracteres) são validados na API.
ALTER TABLE app_user ADD COLUMN about TEXT;
ALTER TABLE profile ADD COLUMN intent TEXT;

-- Tecnologias que o usuário diz conhecer, com o nível. Uma linha por usuário e tecnologia. O
-- level fica como texto (nome do valor do enum SkillLevel).
CREATE TABLE user_skill (
      id            INTEGER PRIMARY KEY AUTOINCREMENT,
      user_id       INTEGER NOT NULL REFERENCES app_user (id),
      technology_id INTEGER NOT NULL REFERENCES technology (id),
      level         VARCHAR(20) NOT NULL,
      created_at    TIMESTAMP NOT NULL
);

-- Uma tecnologia só pode aparecer uma vez por usuário; o índice também serve para listar as
-- habilidades de um usuário.
CREATE UNIQUE INDEX uq_user_skill_user_id_technology_id ON user_skill (user_id, technology_id);

-- Para achar os usuários de uma tecnologia.
CREATE INDEX idx_user_skill_technology_id ON user_skill (technology_id);
