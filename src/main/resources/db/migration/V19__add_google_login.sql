-- Entrar com o Google. google_subject é o id da conta no Google (o e-mail pode mudar, ele não).
ALTER TABLE app_user ADD COLUMN google_subject VARCHAR(255);
-- Se a pessoa já provou que o e-mail é dela (pelo Google ou pelo link de "esqueci minha senha").
ALTER TABLE app_user ADD COLUMN email_verified BOOLEAN NOT NULL DEFAULT FALSE;

CREATE UNIQUE INDEX uq_app_user_google_subject ON app_user (google_subject);
