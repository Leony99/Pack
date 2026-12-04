-- Etiqueta pelo painel (Melhor Envio).
-- CPF do cliente: a transportadora pede o documento de quem recebe (a declaração de conteúdo vai para a Sefaz).
-- Pedido nos customers (para vir preenchido nas próximas compras) e copiado no pedido, como o endereço.
ALTER TABLE customers ADD COLUMN cpf character varying(11);
ALTER TABLE orders ADD COLUMN cliente_cpf character varying(11);

-- O id do serviço escolhido no Melhor Envio (1 = PAC, 2 = SEDEX...): a etiqueta é comprada no mesmo serviço
ALTER TABLE orders ADD COLUMN frete_servico character varying(20);

-- As etiquetas compradas no Melhor Envio para o envio (uma por pacote, ids separados por vírgula). Vazio nos envios
-- registrados à mão. A conferência do rastreio procura os envios com etiqueta ainda a caminho.
ALTER TABLE shipments ADD COLUMN etiqueta_ids character varying(255);
CREATE INDEX shipments_status_idx ON shipments (status);
