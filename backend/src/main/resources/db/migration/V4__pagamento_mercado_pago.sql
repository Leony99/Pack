-- Pagamento pelo Mercado Pago: o pagamento guarda o id dele no Mercado Pago (gateway_id), que o aviso (webhook) usa
-- para achar o pagamento e que o estorno usa para devolver o dinheiro. Vazio nos pagamentos sem gateway (os
-- registrados pela equipe, método OUTRO, e os da aprovação simulada).
ALTER TABLE payments ADD COLUMN gateway_id character varying(40);
ALTER TABLE payments ADD CONSTRAINT payments_gateway_id_key UNIQUE (gateway_id);

-- O cancelamento dos pedidos não pagos no prazo procura os que aguardam pagamento há mais tempo
CREATE INDEX orders_status_criado_em_idx ON orders (status, criado_em);
