-- Frete real (Melhor Envio): o preço depende do peso e das medidas do pacote, então cada produto passa a ter os dados
-- da embalagem em que ele é enviado. Os produtos que já existem recebem uma embalagem típica de roupa dobrada
-- (300 g, 4 x 25 x 30 cm), que o painel ajusta peça por peça. Depois, o DEFAULT sai: produto novo informa os seus.
ALTER TABLE products
    ADD COLUMN peso_gramas integer NOT NULL DEFAULT 300,
    ADD COLUMN altura_cm integer NOT NULL DEFAULT 4,
    ADD COLUMN largura_cm integer NOT NULL DEFAULT 25,
    ADD COLUMN comprimento_cm integer NOT NULL DEFAULT 30;

ALTER TABLE products
    ALTER COLUMN peso_gramas DROP DEFAULT,
    ALTER COLUMN altura_cm DROP DEFAULT,
    ALTER COLUMN largura_cm DROP DEFAULT,
    ALTER COLUMN comprimento_cm DROP DEFAULT;

ALTER TABLE products
    ADD CONSTRAINT products_peso_gramas_check CHECK (peso_gramas BETWEEN 1 AND 30000),
    ADD CONSTRAINT products_medidas_check CHECK (altura_cm BETWEEN 1 AND 100 AND largura_cm BETWEEN 1 AND 100
        AND comprimento_cm BETWEEN 1 AND 100);

-- O pedido guarda o serviço de entrega escolhido pelo nome (PAC, SEDEX, .Package...) e a transportadora. A regra que
-- só aceitava PAC e SEDEX sai: os serviços agora vêm do Melhor Envio. Pedidos antigos: PAC ou SEDEX dos Correios.
ALTER TABLE orders DROP CONSTRAINT orders_frete_tipo_check;
ALTER TABLE orders ALTER COLUMN frete_tipo TYPE character varying(60);
ALTER TABLE orders ADD COLUMN frete_transportadora character varying(60);
UPDATE orders SET frete_transportadora = 'Correios' WHERE frete_tipo IS NOT NULL;
