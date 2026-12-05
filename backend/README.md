# Pack API (backend)

A API REST da loja Pack, em **Spring Boot 4** e **Java 21**, com PostgreSQL. Cobre o fluxo de uma loja: catálogo, estoque, carrinho, cupons, checkout, pagamento, frete, etiqueta de envio e e-mails, com login JWT e acesso por permissão.

**No ar:** [Swagger da Pack API](https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html). Um [despertador](../google-cloud/README.md#despertador) a mantém ligada; se o Google desligá-la mesmo assim, o primeiro acesso leva de 10 a 30 s.

A visão do projeto inteiro (site, produção e CI/CD) está no [README da raiz](../README.md).

## Sumário

- [Stack](#stack)
- [Como rodar](#como-rodar)
- [Testes](#testes)
- [O que a API faz](#o-que-a-api-faz)
- [Segurança](#segurança)
- [Organização do código](#organização-do-código)
- [Migrações do banco (Flyway)](#migrações-do-banco-flyway)
- [Por que usar o Cloud Armor](#por-que-usar-o-cloud-armor)
- [Documentação](#documentação)

## Stack

|              |                                                                   |
| ------------ | ----------------------------------------------------------------- |
| Linguagem    | Java 21                                                           |
| Framework    | Spring Boot 4.1 (Web, Data JPA, Validation, Security)             |
| Autenticação | JWT (HS256) com o OAuth2 Resource Server; senhas em BCrypt        |
| Banco        | PostgreSQL 18, com migrações pelo Flyway                          |
| Documentação | OpenAPI 3 com springdoc (Swagger UI)                              |
| Testes       | JUnit, AssertJ, Mockito, MockMvc e Testcontainers                 |
| Integrações  | Mercado Pago (pagamento), Melhor Envio (frete e etiqueta), Resend (e-mail)   |
| Produção     | Google Cloud Run (API) e Neon (banco), com deploy pelo GitHub Actions |

## Como rodar

Precisa do Docker. De dentro de `backend/`:

```bash
cp .env.example .env          # preencha: senhas do banco, chave do JWT (32+ caracteres) e o admin inicial
docker compose up --build     # sobe o banco e a API em http://localhost:8080
docker compose stop           # desliga, guardando os dados
docker compose logs -f api    # log da API ao vivo
```

**Para programar** (Java 21 na máquina, reinício mais rápido): `docker compose up -d db` e `./mvnw spring-boot:run` (Windows: `mvnw.cmd spring-boot:run`).

- O `.env` fica fora do git. O mesmo modelo tem, comentada, a parte do `.env.prod`, usada só para montar a produção.
- Na primeira subida, o Flyway cria as tabelas, e a API cria as permissões, os papéis e o admin (`ADMIN_EMAIL` e `ADMIN_PASSWORD`).
- **Sem as chaves das integrações**, a API funciona sozinha: o pagamento sai aprovado (simulado), o frete sai de uma tabela por região e os e-mails aparecem no log.
- A imagem Docker tem duas etapas: o Maven compila e só o `.jar` vai para a imagem final (~127 MB, Java 21 em Alpine, sem root).

**Swagger:** `http://localhost:8080/swagger-ui.html` lista e testa todas as rotas. Para as protegidas, faça login (`POST /api/v1/auth/staff/login` com o admin do `.env`, ou `/auth/login` como cliente), copie o `token` e cole em **Authorize**.

```bash
# cadastro de cliente: já devolve o token
curl -X POST localhost:8080/api/v1/auth/register -H "Content-Type: application/json" \
  -d '{"nome":"Maria","email":"maria@email.com","telefone":"21999990000","senha":"minhasenha1"}'
curl localhost:8080/api/v1/auth/me -H "Authorization: Bearer <token>"
```

## Testes

```bash
./mvnw test        # Windows: mvnw.cmd test
```

São 420 testes. Precisam só do Docker ligado: o Testcontainers sobe um PostgreSQL descartável, os testes rodam nele e ele é apagado no fim.

| Tipo         | O que cobre                                                                                    |
| ------------ | ---------------------------------------------------------------------------------------------- |
| Unidade      | Uma classe sozinha, sem Spring nem banco (regras de status, cupons, assinatura do Mercado Pago) |
| Integração   | A aplicação inteira pelo MockMvc: login, permissões, checkout, pagamento, frete, envio e e-mails |
| Concorrência | Compras e movimentos de estoque ao mesmo tempo (dois clientes disputando a última unidade)       |

Os testes ficam em [`src/test/`](src/test/java/com/leonycosta/packapi), nos mesmos pacotes do código. O CI roda tudo a cada envio ao GitHub.

## O que a API faz

- **Catálogo:** produtos com variantes (tamanho e cor, SKU, preço e estoque próprios), fotos, tags e embalagem (peso e medidas, para o frete). Todo produto nasce **inativo**; com pedidos, é desativado, não apagado. Cada tag guarda em qual filtro da loja aparece (estilo, categoria ou coleção). O catálogo é filtrado e paginado no banco, e a busca por nome usa um índice trigrama (`pg_trgm`).
- **Estoque:** só muda por movimento (entrada, saída ou ajuste), que fica no histórico.
- **Carrinho e checkout:** o pedido guarda preço e endereço do momento (*snapshot*), aplica cupom fixo ou percentual e trava o estoque de cada variante no banco (`SELECT ... FOR UPDATE`): duas compras ao mesmo tempo nunca vendem a mesma unidade. Faltou estoque, nada é gravado. Pede o CPF de quem recebe (a etiqueta exige), conferido e guardado na conta.
- **Pedido:** aguardando pagamento → pago → em separação → enviado → entregue, sem pular etapas. Cancelar antes do envio devolve o estoque e estorna o pagamento. O cliente cancela enquanto o pedido aguarda pagamento ou está pago.
- **Pagamento pelo Mercado Pago (Checkout Pro):** o cliente paga na página do Mercado Pago (Pix ou cartão).
  - O aviso (webhook) tem a assinatura conferida, e a API consulta o pagamento lá antes de mudar o pedido, conferindo o valor e a moeda.
  - Na volta, o site pede `/payment/conferir`, sem esperar o aviso.
  - Pedido não pago em 30 min (+10 de folga) é cancelado e as peças voltam. A conferência roda nas próprias chamadas, sem tarefa agendada, para o banco poder dormir.
  - Cancelar um pedido pago estorna; um pagamento que chega com o pedido já cancelado é devolvido.
  - Sem `MERCADO_PAGO_TOKEN`, o pagamento sai aprovado (simulado). No teste, use um comprador de teste do Mercado Pago: ele recusa misturar conta de teste com conta real.
- **Frete pelo Melhor Envio:** cotado pelo CEP, pelo peso e pelas medidas das peças, com uma opção por serviço. Mais barato grátis a partir de R$ 200; prazo com 2 dias de separação. O checkout manda o preço que o cliente viu, e a API recusa se mudou. Sem token, ou com o Melhor Envio fora, o frete sai de uma tabela por região.
- **Etiqueta pelo Melhor Envio:** no pedido pago, a equipe compra a etiqueta pelo painel, no serviço que o cliente escolheu.
  - Uma etiqueta por caixa, com declaração de conteúdo (sem nota fiscal), paga com o saldo da carteira. Sem saldo, aparece a mensagem do Melhor Envio.
  - O rastreio é conferido lá no começo das chamadas (no máximo a cada 30 min, sem tarefa agendada) e ao abrir o pedido no painel: postada → enviado, com o código; entregue → entregue.
  - Cancelar o pedido cancela a etiqueta ainda não postada. O remetente vem das variáveis `REMETENTE_*` (hoje com CPF; CNPJ quando a loja abrir).
- **E-mails pelo Resend:** boas-vindas, nova senha e um aviso a cada mudança do pedido, enviados depois da gravação no banco. Sem `RESEND_API_KEY`, saem no log. Sem domínio verificado, só chegam ao dono da conta do Resend.
- **Esqueci minha senha:** link por e-mail, válido por 30 min e uma vez só; o banco guarda só o hash do token.
- **Painel da equipe:** pedidos, produtos (ativos e inativos), estoque, cupons, clientes, colaboradores, mensagens do contato, newsletter e o resumo da visão geral. Fotos vão para o Cloud Storage, com o tipo conferido pelos primeiros bytes.
- **Padrões:** listas paginadas (`?pagina=0&tamanho=20`, até 100) e erros sempre no mesmo JSON.

## Segurança

Clientes e funcionários entram e recebem um JWT (`Authorization: Bearer <token>`).

- **Sem login:** só o catálogo, o frete, o contato e a newsletter.
- **Cliente:** só o próprio cadastro, endereços, carrinho e pedidos.
- **Funcionário:** o que o papel permite, lido do banco a cada requisição (tirar uma permissão vale na hora). Papéis: ADMIN (tudo), ESTOQUISTA (catálogo e estoque), ATENDENTE (pedidos e clientes) e SUPERVISOR (os dois).

**Limites:**

- 5 senhas erradas do mesmo e-mail e IP, ou 20 falhas do mesmo IP, bloqueiam por 15 min; o mesmo para quem tenta adivinhar cupons.
- 120 requisições por minuto por IP em todas as rotas (no IPv6, por bloco /64), antes da segurança e do banco ([`LimitePorIp`](src/main/java/com/leonycosta/packapi/config/LimitePorIp.java)).
- Bloqueado, a API responde **429** com `Retry-After`.
- O site chama a API pelo próprio servidor e manda o IP real do visitante com uma chave combinada ([`IpDoVisitante`](src/main/java/com/leonycosta/packapi/config/IpDoVisitante.java)); sem a chave, o cabeçalho é ignorado.

Todas as regras de acesso ficam em [`SecurityConfig`](src/main/java/com/leonycosta/packapi/config/SecurityConfig.java). Cada ataque barrado e a defesa estão no [`docs/SEGURANCA.md`](../docs/SEGURANCA.md).

## Organização do código

Pacotes por domínio (*package-by-feature*), cada um com entidade, repository, service, controller e DTOs:

```
src/main/java/com/leonycosta/packapi/
├── staff/      funcionários, papéis e permissões
├── customer/   clientes, endereços, newsletter e contato
├── cart/       carrinho
├── order/      pedido, itens, pagamento (e o gateway do Mercado Pago), envio, cupons e frete
├── product/    produto, variantes, fotos, tags, tamanhos, cores e estoque
├── auth/       login, cadastro, token e nova senha
├── email/      envio pelo Resend e os modelos dos e-mails
├── config/     segurança, JWT, Swagger, limite por IP e paginação
└── exception/  erros padronizados
```

O mapa completo está no [`estrutura-pacotes.svg`](../docs/backend/estrutura-pacotes.svg).

## Migrações do banco (Flyway)

O banco muda só por **migrações**: arquivos SQL numerados em [`src/main/resources/db/migration`](src/main/resources/db/migration), que o Flyway roda na subida, em ordem, antes do Hibernate. O Hibernate só confere (`ddl-auto=validate`): se uma `@Entity` não bater com o banco, a API não sobe.

**Para mudar o banco:** crie o próximo arquivo (`V5__o_que_muda.sql`) e mude a `@Entity` no mesmo commit. Um valor novo num enum precisa trocar a regra `CHECK` na migração; o `RegrasDosEnumsTest` acusa se faltar.

**Cuidados:**

- uma migração que já rodou nunca é editada (o Flyway confere o checksum): erro se corrige com uma migração nova;
- uma migração pesada atrasa a subida da API;
- antes de apagar ou reescrever dados, confira a restauração do Neon, que serve de backup.

A produção entrou no Flyway marcada como "já na versão 1" (`baseline-on-migrate`), sem rodar a V1.

## Por que usar o Cloud Armor

O limite por IP roda **dentro** da API: quando ele recusa, o Cloud Run já contou a requisição na cota grátis (2 milhões por mês). Um ataque grande pode gastar a cota e fazer o disjuntor de custos tirar a API do ar.

```
hoje:         atacante ──► Cloud Run (conta) ──► LimitePorIp ──► 429
com o Armor:  atacante ──► balanceador + Cloud Armor ──► 429   (não chega ao Cloud Run)
```

O **Cloud Armor** barra antes, na borda, com limite por IP, regras prontas contra ataques conhecidos e bloqueio por país. Exige um balanceador de carga com domínio próprio, e o Cloud Run passaria a aceitar só o balanceador.

**Por que não está feito:** custa todo mês (o balanceador, por volta de US$ 18, mais o Armor por regra e por requisição), e o projeto é de custo zero. Vale quando a API tiver uso real.

## Documentação

Os diagramas da API ficam em [`docs/backend/`](../docs/backend/), na raiz do projeto, gerados a partir do código:

- [`erd.svg`](../docs/backend/erd.svg): tabelas, colunas e relações;
- [`estrutura-pacotes.svg`](../docs/backend/estrutura-pacotes.svg) e [`estrutura-pastas.svg`](../docs/backend/estrutura-pastas.svg): a organização do código;
- [`rotas.svg`](../docs/backend/rotas.svg): cada endpoint, quem pode acessar e o que faz;
- [`fluxo.svg`](../docs/backend/fluxo.svg): uma requisição real (adicionar ao carrinho) pelo código de cada etapa, com os erros possíveis.
