-- Links de nova senha ("esqueci minha senha"), um por pedido de recuperação.
-- Guarda só o hash SHA-256 do token: quem ler o banco não consegue usar o link, porque o token em si só existe
-- no e-mail do cliente. Apagar o cliente apaga os links dele.
CREATE TABLE password_reset_tokens (
    id uuid NOT NULL,
    customer_id uuid NOT NULL,
    token_hash character varying(64) NOT NULL,
    expira_em timestamp(6) without time zone NOT NULL,
    usado_em timestamp(6) without time zone,
    criado_em timestamp(6) without time zone NOT NULL,
    CONSTRAINT password_reset_tokens_pkey PRIMARY KEY (id),
    CONSTRAINT uk_password_reset_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_tokens_customer FOREIGN KEY (customer_id)
        REFERENCES customers (id) ON DELETE CASCADE
);

CREATE INDEX idx_password_reset_tokens_customer ON password_reset_tokens (customer_id);
