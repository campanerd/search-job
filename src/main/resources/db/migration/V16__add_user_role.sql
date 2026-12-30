-- Papel do usuário: USER (padrão), DEV (pode rodar a busca de vagas) ou ADMIN (pode tudo o que o DEV faz).
-- Quem já existe vira USER; a promoção é feita à mão no banco.
ALTER TABLE app_user ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'USER';
