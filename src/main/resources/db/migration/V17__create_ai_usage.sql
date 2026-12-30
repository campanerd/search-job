-- Quantas vezes cada usuário usou a IA em cada dia. Só quem tem o papel USER é contado.
CREATE TABLE ai_usage (
     user_id     BIGINT  NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
     usage_day   DATE    NOT NULL,
     requests    INTEGER NOT NULL,
     PRIMARY KEY (user_id, usage_day)
);
