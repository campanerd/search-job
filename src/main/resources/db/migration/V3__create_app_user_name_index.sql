-- Nome único sem diferenciar maiúsculas e minúsculas
CREATE UNIQUE INDEX uq_app_user_name ON app_user (lower(name));
