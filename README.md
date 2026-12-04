# Pack

[![CI/CD](https://github.com/Leony99/Pack/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/Leony99/Pack/actions/workflows/ci-cd.yml)

E-commerce de roupas. O repositório é um monorepo:

| Pasta | O que tem |
|---|---|
| [`backend/`](backend/) | API REST em Spring Boot (descrita abaixo) |
| [`frontend/`](frontend/) | Loja em TanStack Start (React 19): loja, área do cliente e painel administrativo, com dados de demonstração; o catálogo já pode vir da API ([resumo](#frontend-loja-pack) e [explicação completa](frontend/README.md)) |
| [`.github/`](.github/) | CI/CD no GitHub Actions: o workflow (`workflows/`) e os passos de cada etapa (`actions/`), com testes e publicação automáticos ([explicação](.github/workflows/README.md)) |
| [`google-cloud/`](google-cloud/) | Produção no Google Cloud: os scripts `gcloud` que montaram tudo, a função do disjuntor de custos, os limitadores e o banco no Neon ([explicação](google-cloud/README.md)) |

## Sumário

- [Backend: Pack API](#backend-pack-api)
- [Stack](#stack)
- [O que a API faz](#o-que-a-api-faz)
- [Segurança](#segurança)
- [Organização do código](#organização-do-código)
- [Como rodar](#como-rodar)
  - [1. Configuração](#1-configuração)
  - [2A. Com Docker](#2a-com-docker-só-precisa-do-docker)
  - [2B. Pelo Maven](#2b-pelo-maven-para-programar-precisa-de-java-21-e-docker)
  - [Testando pelo navegador (Swagger)](#testando-pelo-navegador-swagger)
  - [Exemplo rápido](#exemplo-rápido)
- [Testes](#testes)
- [Frontend: loja PACK](#frontend-loja-pack)
- [CI/CD](#cicd)
- [Documentação](#documentação)
- [Próximos passos](#próximos-passos)
  - [Migrações do banco (Flyway)](#migrações-do-banco-flyway)
  - [Por que usar o Cloud Armor](#por-que-usar-o-cloud-armor)
- [Autor](#autor)

## Backend: Pack API

API REST de um e-commerce de roupas, feita com **Spring Boot 4** e **Java 21**. Cobre o fluxo completo de uma loja: catálogo com variantes (tamanho e cor), estoque, carrinho, cupons, checkout, pagamento e envio. Tem login com JWT e controle de acesso por permissão.

Projeto de portfólio, desenvolvido para estudar como uma API de verdade é organizada, protegida, testada e publicada.

**API no ar:** [Swagger da Pack API](https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html). O primeiro acesso pode levar até 1 minuto: a hospedagem é gratuita e a API desliga quando ninguém está usando.

## Stack

| | |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 4.1 (Web, Data JPA, Validation, Security) |
| Autenticação | JWT (HS256) com o OAuth2 Resource Server do Spring; senhas em BCrypt |
| Banco | PostgreSQL 18, com migrações pelo Flyway |
| Documentação da API | OpenAPI 3 com springdoc (Swagger UI) |
| Testes | JUnit 6, AssertJ, Mockito, MockMvc e Testcontainers |
| Containers | Docker e Docker Compose |
| CI/CD | GitHub Actions |
| Produção | Google Cloud Run (API) e Neon (banco) |
| E-mail | Resend (API REST), com os modelos em HTML na própria API |
| Outros | Lombok, Maven Wrapper |

## O que a API faz

- **Catálogo:** produtos com slug automático, variantes com SKU, preço próprio e estoque, imagens, tags, tamanhos e cores. A busca por nome ignora acentos e maiúsculas e exige pelo menos 3 letras (com menos, responde 400). Cada tag guarda em qual filtro da loja aparece (estilo, categoria ou coleção, escolhido na aba Tags do painel), e a própria tag é a opção do filtro. Todo produto nasce com pelo menos uma tag de estilo e exatamente uma de categoria; a de coleção é opcional. Ao subir, a API garante os estilos fixos `casual` e `treino` (não podem ser apagados nem mudar) e, num banco sem categorias, cria `camisa`, `bermuda` e `conjunto`. Produtos e variantes guardam a data de cadastro (a loja usa para o selo NOVO), e `GET /products/mais-vendidos` devolve o ranking de vendas dos pedidos pagos: os dos últimos 90 dias, depois os de sempre e, faltando, os produtos mais novos (o ranking fica guardado na memória por 3 dias). O catálogo é filtrado pelo banco: `GET /products?estilo=&categoria=&colecao=&novidades=&disponiveis=&ordem=` devolve só a página pedida, `GET /products/drop-em-destaque` acha o drop da home em duas consultas pequenas e `GET /tags/colecoes` lista as coleções em ordem de lançamento. As imagens, tags e variantes de uma página saem em lote (`default_batch_fetch_size`), sem uma consulta por produto. Todo produto nasce **inativo** e só aparece na loja depois de ativado (`PATCH /products/{id}/ativar`); desativar tira da loja sem perder pedidos, estoque nem fotos, e a página do produto passa a mostrá-lo como indisponível. Um produto (ou variante) só pode ser apagado se nunca esteve em um pedido; se esteve, o caminho é desativar. Apagando, o histórico de estoque continua, com o SKU. O pedido guarda o SKU, o preço e o nome do produto na compra, e o envio guarda a data da entrega (`entregue_em`).
- **Busca com índice:** a busca acha o termo em qualquer posição do nome (`LIKE '%termo%'`), e um índice comum não ajuda nisso. Por isso, o banco tem um índice trigrama (extensão `pg_trgm`, criado pela migração V1), que guarda os pedaços de 3 letras de cada nome. Quem decide usá-lo é o próprio PostgreSQL: com poucos produtos ele lê a tabela, que é mais barato, e passa a usar o índice sozinho quando ela cresce. A expressão da busca e a do índice vêm da mesma constante, e um teste confere que a busca usa o índice.
- **Estoque:** só muda por movimento (entrada, saída ou ajuste), que fica registrado no histórico; editar a variante não mexe no estoque. Cada movimento vai até 100.000 unidades, o ajuste pode zerar o estoque, e há uma consulta de estoque baixo.
- **Carrinho e checkout:**
  - o pedido guarda o preço e o endereço do momento da compra, como um *snapshot*;
  - cupons podem ser fixos ou percentuais;
  - se o estoque acabar no meio do checkout, nada é gravado (rollback);
  - compras simultâneas não vendem a mesma unidade duas vezes: o estoque de cada variante é travado no banco (`SELECT ... FOR UPDATE`) enquanto o pedido é gravado;
  - o carrinho também é travado enquanto é alterado ou vira pedido: um duplo clique não cria linhas repetidas nem dois pedidos;
  - um pedido de total zero (cupom que cobre tudo) já nasce pago.
- **Pedido:**
  - o status só avança na ordem: aguardando pagamento → pago → em separação → enviado → entregue;
  - o pedido pode ser cancelado antes do envio: o cancelamento devolve o estoque, estorna o pagamento aprovado e recusa o pendente;
  - o pedido só fica pago pela aprovação de um pagamento, que precisa ter o valor exato do pedido. Pagamentos recebidos por fora são registrados por um funcionário, com o método `OUTRO`;
  - o pagamento segue PENDENTE → APROVADO → ESTORNADO, ou PENDENTE → RECUSADO, sem voltar atrás;
  - o envio só é aceito depois do pagamento aprovado e segue PREPARANDO → DESPACHADO → ENTREGUE. Quando o pacote volta para a loja (a transportadora não entregou ou o cliente devolveu), o envio vira DEVOLVIDO: o pedido fica devolvido, o estoque volta e o pagamento é estornado;
  - o funcionário muda o status do pedido direto só para cancelar. Os outros status vêm do pagamento e do envio, que registram como foi pago e por onde foi entregue;
  - o próprio cliente cancela o pedido (`POST /orders/{id}/cancelar`) enquanto ele está aguardando pagamento ou pago. Em separação, o pacote já está sendo montado, e o cancelamento é pelo atendimento;
- **Frete:** cotado no [Melhor Envio](https://melhorenvio.com.br) pelo CEP, pelo peso e pelas medidas da embalagem de cada produto (`POST /frete { cep, itens: [{ produtoId, varianteId, quantidade }] }`, público). Volta uma opção por serviço (PAC, SEDEX, Jadlog...), com o preço, o prazo e a transportadora.
  - A opção mais barata sai grátis a partir de R$ 200 em produtos (antes do cupom); as outras são cobradas.
  - O prazo é o do Melhor Envio (dias úteis a partir da postagem) mais os dias que a loja leva para separar e postar o pedido: `FRETE_DIAS_SEPARACAO`, 2 por padrão (`ComDiasDeSeparacao`). Vale também para a tabela de reserva. Se a conta do Melhor Envio tiver dias adicionais configurados, eles já vêm no prazo (`custom_delivery_time`) e somam com estes.
  - O checkout recebe o id da opção escolhida (`frete: "1"`) e o preço que o cliente viu (`freteValor`, opcional). A API refaz a cotação com o carrinho guardado nela e soma o preço ao total, e o cupom desconta só os produtos. Se o preço refeito não for o que o cliente viu, o pedido é recusado com "O frete mudou para R$ X. Confira e conclua de novo", e o site mostra as opções com o preço novo. O `freteValor` só confere: o preço sempre vem da API.
  - Cotações iguais (mesmo CEP e mesmas peças) ficam guardadas por 10 minutos: o cliente paga o preço que viu, e a rota pública não gasta a cota do Melhor Envio.
  - Sem `MELHOR_ENVIO_TOKEN` (desenvolvimento e testes), o frete sai de uma tabela por região do CEP. Na produção, a tabela é a reserva se o Melhor Envio não responder. A cotação da reserva não é guardada: o próximo cálculo tenta o Melhor Envio de novo, e a loja volta ao preço real assim que ele voltar.
  - Cada produto tem peso (g) e medidas da embalagem (cm), obrigatórios ao criar (migração V3). Os produtos que já existiam receberam 300 g e 4 × 25 × 30 cm;
- **Pagamento pelo [Mercado Pago](https://www.mercadopago.com.br/developers) (Checkout Pro):** o cliente paga numa página do Mercado Pago, e o aviso dele (webhook) marca o pedido como pago.
  - `POST /orders/{id}/payment { metodo, valor }` (o dono do pedido) cria uma "preferência" no Mercado Pago com o total do pedido e devolve a página onde o cliente paga (`checkoutUrl`). A página mostra só o que ele escolheu no checkout: Pix ou cartão (boleto não, porque leva dias). Enquanto o pedido não for pago, pode ser pedida de novo, por exemplo para trocar Pix por cartão.
  - O aviso chega em `POST /pagamentos/mercado-pago` (público, quem chama é o Mercado Pago), com a assinatura conferida (`AssinaturaDoMercadoPago`). A API não confia no conteúdo do aviso: consulta o pagamento no Mercado Pago com o próprio token e só então muda o pedido (`PaymentService.sincronizar`). O valor e a moeda precisam bater com o total do pedido; um aviso repetido não muda nada; um pagamento recusado deixa o cliente tentar de novo.
  - Na volta da página de pagamento, o site pede `POST /orders/{id}/payment/conferir`, e a API pergunta ao Mercado Pago, sem esperar o aviso.
  - **Prazo para pagar:** 30 minutos desde o pedido (`app.pagamento.prazo-minutos`; a resposta do pedido traz `pagarAte`). Passado o prazo e mais 10 minutos de folga, o pedido é cancelado e as peças voltam para a loja (`PrazoDePagamento`). Antes de cancelar, a API confere no Mercado Pago se algum pagamento foi aprovado (o aviso pode ter se perdido) e cancela lá o Pix gerado e não pago. A conferência roda no começo das chamadas à API, no máximo a cada 2 minutos, e não numa tarefa agendada: assim o banco só é consultado quando alguém já está usando a loja, e o Neon pode dormir.
  - **Estorno:** cancelar um pedido pago (pelo cliente, pela equipe ou pela devolução do pacote) devolve o dinheiro pelo Mercado Pago, com uma chave de idempotência. Se o estorno falhar, nada muda e quem cancelou vê o erro. Um pagamento que chega com o pedido já cancelado é devolvido. Um estorno feito no painel do Mercado Pago cancela o pedido e devolve o estoque.
  - A equipe não aprova no painel um pagamento do Mercado Pago (quem sabe se o dinheiro entrou é ele). Pagamentos recebidos por fora continuam com o método `OUTRO` e a aprovação da equipe, e não vencem.
  - Sem `MERCADO_PAGO_TOKEN` (desenvolvimento, testes e a loja de demonstração), nenhum dinheiro passa pela API: com `app.pagamento.aprovacao-simulada=true` (o padrão; `PAGAMENTO_SIMULADO=false` desliga), o pagamento já nasce aprovado; senão, a equipe aprova. O token de teste antigo (`TEST-...`) usa a página do sandbox. Nas aplicações novas, a credencial de teste também começa com `APP_USR-` e usa a página normal: o pagamento de teste é feito com um comprador de teste (painel → Contas de teste), porque o Mercado Pago recusa misturar uma conta de teste com uma real ("Uma das partes... é de teste").
- **Carrinho e cupom:** o cliente muda a quantidade de um item (`PATCH .../cart/items/{itemId}`) e confere o cupom antes de fechar (`GET /coupons/validar?codigo=`, com o mesmo limite de 5 erros por 15 minutos do checkout). Os itens do carrinho trazem o produto, o nome e a foto;
- **Endereço:** tem bairro, apelido (Casa, Trabalho) e um endereço principal por cliente. O primeiro cadastrado vira o principal; marcar outro troca; apagar o principal passa para outro. O pedido guarda o bairro e o complemento junto com o resto do endereço;
- **Painel da equipe:** a lista de todos os pedidos (`GET /orders`, com filtro de status), a de produtos com ativos e inativos (`GET /products/painel`, com busca por nome e tag), a edição de funcionário (`PUT /staff/{id}`; ninguém tira de si o acesso à equipe) e o resumo da visão geral (`GET /painel/resumo`), contado no banco numa chamada só e com só as áreas das permissões de quem pede;
- **Contato:** o formulário da loja grava a mensagem (`POST /contato`, com o limite por IP do cadastro), e quem tem `CUSTOMER_READ` lê a caixa de entrada e marca como respondida. Trocas e devoluções chegam por aqui;
- **Fotos dos produtos:** o painel envia a foto (`POST /products/{id}/images/upload`, até 5 MB). A API confere o tipo pelos primeiros bytes (JPEG, PNG, WebP ou AVIF; um HTML com nome .jpg é recusado), dá um nome novo e guarda no bucket do Cloud Storage (`IMAGENS_BUCKET`), pela API REST dele, com a identidade do Cloud Run (sem chave guardada). Sem o bucket (desenvolvimento e testes), guarda na pasta `IMAGENS_PASTA` e serve em `/imagens/...`. Apagar a foto ou o produto apaga o arquivo;
- **Newsletter:** qualquer pessoa se inscreve (`POST /newsletter`, com o limite por IP do cadastro, e a mesma resposta para quem já estava na lista). O cliente entra e sai pela área dele, sempre com o e-mail da conta. A lista e as mudanças nela exigem `STAFF_MANAGE`; sair da lista não apaga a inscrição, só a desativa;
- **Banco:** a estrutura muda só por migrações do Flyway (ver [Migrações do banco (Flyway)](#migrações-do-banco-flyway)). O Hibernate só confere (`ddl-auto=validate`), e as regras que limitam os valores de cada enum também vêm das migrações;
- **Esqueci minha senha:** `POST /auth/recuperar-senha` manda por e-mail um link de nova senha, e `POST /auth/redefinir-senha` troca a senha com o token do link.
  - A resposta do pedido é sempre 202, exista a conta ou não: a tela não serve para descobrir quem tem cadastro.
  - O token tem 256 bits aleatórios, e o banco guarda só o hash SHA-256 dele (tabela `password_reset_tokens`, migração V2).
  - O link vale 30 minutos e uma vez só; um link novo invalida os anteriores; cada e-mail recebe no máximo 3 links a cada 15 minutos.
  - Só para clientes: a senha de um funcionário é trocada pelo admin.
- **Boas-vindas:** quem cria a conta pelo site (`POST /auth/register`) recebe um e-mail de boas-vindas, que também sai depois da gravação (`ContaCriada` → `EmailDeBoasVindas`). Um cadastro recusado (e-mail repetido) não manda nada.
- **E-mails do pedido:** "pedido recebido" no checkout e um aviso a cada mudança de status (pago, em separação, enviado com o rastreio, entregue, cancelado, devolvido), com os itens, o total e o link do pedido.
  - O e-mail sai depois que o banco grava (`@TransactionalEventListener(AFTER_COMMIT)`): um checkout desfeito não avisa ninguém, e um envio que falha não desfaz o pedido.
  - O envio é síncrono, com 5 segundos de limite: no Cloud Run, a CPU só fica ligada durante a requisição, e um envio depois da resposta poderia não terminar.
- **Envio de e-mail:** pelo [Resend](https://resend.com), com a chave em `RESEND_API_KEY`. Sem a chave (desenvolvimento e testes), o e-mail aparece inteiro no log da API, com o link de nova senha. Na produção sem a chave, o log mostra só o assunto.
  - Sem domínio próprio verificado no Resend, o remetente é o de testes dele (`onboarding@resend.dev`), que só entrega para o e-mail da conta do Resend. Com um domínio, basta trocar `EMAIL_REMETENTE`, sem mudar código.
  - Os modelos (`email/ModelosDeEmail`) seguem o visual da loja e escapam todo texto que vem do cliente.
- **Conta do cliente:** sem pedidos, apagar a conta apaga o cadastro. Com pedidos, os dados pessoais são anonimizados e os pedidos ficam como histórico.
- **Listagens paginadas:** produtos, clientes, funcionários, cupons, pedidos e movimentos de estoque vêm em páginas (`?pagina=0&tamanho=20`, no máximo 100 por página), com os totais para montar a navegação:

  ```json
  { "itens": [ ... ], "pagina": 0, "tamanho": 20, "totalItens": 347, "totalPaginas": 18 }
  ```
- **Erros padronizados:** 400, 401, 403, 404, 409 e 422 vêm sempre no mesmo formato JSON.

## Segurança

Clientes e funcionários fazem login e recebem um token JWT, que vai no cabeçalho `Authorization: Bearer <token>` das requisições seguintes.

- **Sem login:** só é possível ver o catálogo.
- **Cliente:** acessa apenas o próprio cadastro, endereços, carrinho e pedidos.
- **Funcionário:** o que pode fazer depende das permissões do papel dele. Elas são lidas do banco a cada requisição: excluir um funcionário, trocar o papel dele ou tirar uma permissão do papel vale na hora, mesmo para um token já emitido.

| Papel | Permissões |
|---|---|
| ADMIN | todas |
| ESTOQUISTA | catálogo e estoque |
| ATENDENTE | pedidos e consulta de clientes |
| SUPERVISOR | estoquista + atendente |

**Limite de tentativas** no login e no cadastro, contra quem tenta adivinhar senhas:
- 5 senhas erradas do mesmo e-mail, vindas do mesmo IP, bloqueiam esse par por 15 min;
- 20 falhas ou cadastros vindos do mesmo IP bloqueiam o IP por 15 min.

O mesmo vale para os **cupons**, contra quem tenta adivinhar um código: 5 códigos errados (inexistentes ou vencidos) no checkout deixam o cliente 15 min sem poder usar cupom. A compra sem cupom continua liberada.

Bloqueado, a API responde **429** com o cabeçalho `Retry-After` (os segundos que faltam), sem nem conferir a senha ou o cupom. Isso também protege a cota grátis: cada conferência de senha (BCrypt) gasta CPU de propósito.

**Limite geral por IP**, em todas as rotas: no máximo 120 requisições por minuto do mesmo IP. Para IPv6, conta o bloco /64 inteiro, porque cada casa recebe um bloco e poderia trocar de endereço à vontade. Passou disso, a API responde 429 com `Retry-After` até o minuto acabar.
- O filtro ([`LimitePorIp`](backend/src/main/java/com/leonycosta/packapi/config/LimitePorIp.java)) roda antes da segurança e dos controllers: uma requisição recusada não confere token nem consulta o banco.
- Sem ele, um único IP poderia disparar buscas no catálogo, que é público e fazia cada busca ler a tabela inteira (agora tem índice), até gastar a cota grátis de CPU e o [disjuntor de custos](google-cloud/README.md#disjuntor-de-custos) tirar a API do ar.
- **O IP é o do visitante, mesmo pelo site:** o site chama a API pelo próprio servidor (BFF), então todos os visitantes chegariam com o IP dele e dividiriam os limites. O servidor do frontend manda o IP de cada visitante num cabeçalho, junto com uma chave combinada (`BFF_CHAVE`, no Secret Manager), e o filtro [`IpDoVisitante`](backend/src/main/java/com/leonycosta/packapi/config/IpDoVisitante.java), que roda antes de todos, só aceita esse IP quando a chave confere (comparada em tempo constante). Sem a chave, o cabeçalho é ignorado: quem chama a API direto não consegue fingir ser outro IP.
- **O que ele não resolve:** o Cloud Run conta cada requisição antes de ela chegar à API, então um ataque grande ou vindo de muitos IPs ainda gasta a cota de requisições. Barrar antes exige o [Cloud Armor](#por-que-usar-o-cloud-armor).
- **Cuidado com o frontend:** se ele chamar a API pelo próprio servidor (renderização no servidor do TanStack Start), todos os visitantes chegam com o IP desse servidor. Nesse caso, esse IP precisa de um limite próprio.

**Carrinho:** no máximo 99 unidades de cada item, contando o que já está nele. Sem esse teto, uma soma enorme "dava a volta" no `int` e virava um número negativo, que o checkout usava para baixar o estoque.

Todas as regras de acesso ficam em um só lugar: [`SecurityConfig`](backend/src/main/java/com/leonycosta/packapi/config/SecurityConfig.java).

## Organização do código

Os pacotes seguem o modelo *package-by-feature*, agrupados por categoria. Cada domínio tem a própria pasta, com entidade, repository, service, controller e DTOs:

```
backend/src/main/java/com/leonycosta/packapi/
├── staff/      staff, role, permission, role_permission
├── customer/   customer, address, newsletter, contato
├── cart/       cart, cart_item
├── order/      order, order_item, payment, shipment, coupon
├── product/    product, product_variant, product_image, product_tag, size, color, inventory
├── auth/       login, cadastro, geração do token e regras de "dono"
├── config/     SecurityConfig, JwtConfig, OpenApiConfig, Pagina
├── enums/
└── exception/  GlobalExceptionHandler e erros padronizados
```

## Como rodar

### 1. Configuração

Crie o arquivo de configuração local a partir do modelo, dentro de `backend/`, e preencha os valores:
- as senhas do banco local;
- a chave do JWT, com pelo menos 32 caracteres;
- o admin inicial;
- opcional: a chave do Resend (`RESEND_API_KEY`), para os e-mails saírem de verdade. Sem ela, cada e-mail aparece no log da API (`docker compose logs -f api`), com o link de nova senha.

O `.env` não vai para o git, e as duas formas de rodar abaixo leem esse mesmo arquivo. O mesmo modelo tem, comentada, a parte do `.env.prod`, que só é usada para montar a produção (ver [`google-cloud/`](google-cloud/README.md)).

```bash
cd backend
cp .env.example .env
```

Os comandos abaixo rodam de dentro de `backend/`, onde ficam o `docker-compose.yml` e o `.env`.

### 2A. Com Docker (só precisa do Docker)

```bash
docker compose up --build     # sobe o banco e a API
docker compose stop           # desliga (os containers e os dados ficam guardados)
docker compose down -v        # desliga e apaga os dados
docker compose logs -f api    # log da API ao vivo
```

O que acontece:

1. **O Compose lê o [`backend/docker-compose.yml`](backend/docker-compose.yml)** e o `backend/.env`.
2. **Monta a imagem da API** seguindo o [`backend/Dockerfile`](backend/Dockerfile), em duas etapas:

   ```
   ┌─ etapa "build" ─────────────────┐      ┌─ imagem final ──────────────────────┐
   │ Maven + JDK 21                  │      │ só o Java (JRE 21, base Alpine)     │
   │ 1. copia o pom.xml e baixa as   │ ───► │ app.jar                             │
   │    dependências (fica em cache) │ .jar │ usuário "pack", sem root            │
   │ 2. copia o código e compila     │      │ java -XX:MaxRAMPercentage=75 -jar   │
   └─────────────────────────────────┘      └─────────────────────────────────────┘
          descartada no fim                        ~127 MB, é o que roda
   ```

   - O Maven e o código-fonte ficam na etapa descartada. A imagem final leva só o `.jar` e o Java.
   - O `pom.xml` é copiado antes do código: quando só o código muda, as dependências já baixadas são reaproveitadas.
   - A API roda com um usuário comum, sem root. A JVM usa no máximo 75% da memória do container, para não ser encerrada por passar do limite.
   - O [`.dockerignore`](backend/.dockerignore) deixa de fora o `target/`, os docs e os `.env`. Senhas nunca entram na imagem.
3. **Sobe o container `db`:**
   - usa a imagem `postgres:18`, a mesma versão de produção;
   - os dados ficam no volume `pack-db-data` (o projeto do Compose se chama `pack`, então o nome completo é `pack_pack-db-data`);
   - o Compose testa a cada 5 s se o banco já aceita conexões.
4. **Sobe o container `api`** só quando o banco responde. Dentro da rede do Compose, a API encontra o banco pelo nome: `jdbc:postgresql://db:5432/pack-db`.

### 2B. Pelo Maven (para programar; precisa de Java 21 e Docker)

```bash
docker compose up -d db       # só o banco, no Docker
./mvnw spring-boot:run        # Windows: mvnw.cmd spring-boot:run
```

A API roda direto no Java da sua máquina, o que deixa o reinício mais rápido enquanto você programa. Ela lê o `.env` da pasta `backend/` e conecta em `localhost:5432`.

Nas duas formas, a API sobe em `http://localhost:8080/api/v1`. As tabelas são criadas pelo Hibernate. As permissões, os papéis e o admin inicial (definido por `ADMIN_EMAIL` e `ADMIN_PASSWORD`) são criados na primeira execução.

### Testando pelo navegador (Swagger)

Abra `http://localhost:8080/swagger-ui.html` (ou o [link da API no ar](https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html)). A página lista todas as rotas, com os campos que cada uma recebe e devolve, e permite testá-las direto ali.

Para as rotas protegidas:
1. Faça login em `POST /api/v1/auth/staff/login` com o admin do `.env` (ou em `/auth/login`, como cliente).
2. Copie o `token` da resposta.
3. Clique em **Authorize** e cole o token.

A especificação OpenAPI, em JSON, fica em `/v3/api-docs` e pode ser importada no Postman.

### Exemplo rápido

```bash
# cadastro de cliente: já devolve o token
curl -X POST localhost:8080/api/v1/auth/register -H "Content-Type: application/json" \
  -d '{"nome":"Maria","email":"maria@email.com","telefone":"21999990000","senha":"minhasenha1"}'

# rota protegida, usando o token recebido
curl localhost:8080/api/v1/auth/me -H "Authorization: Bearer <token>"

# trocar a senha (pede a atual; errada → 422)
curl -X PATCH localhost:8080/api/v1/auth/senha -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" -d '{"senhaAtual":"minhasenha1","novaSenha":"outrasenha2"}'
```

## Testes

São 249 testes, que rodam com um comando. É preciso ter o Docker ligado, mas não precisa de `.env` nem do banco de desenvolvimento:

```bash
cd backend
./mvnw test        # Windows: mvnw.cmd test
```

Os passos:
1. O Maven compila o código e os testes.
2. O **Testcontainers** sobe um PostgreSQL 18 novo e descartável no Docker.
3. Os testes rodam contra esse banco.
4. No fim, o container é apagado.

| Tipo | O que faz | Exemplos |
|---|---|---|
| Unidade | Testa uma classe sozinha, sem Spring nem banco; roda em milissegundos | Regras de status do pedido; `CouponService` com o repositório substituído por um mock (Mockito) |
| Integração | Sobe a aplicação inteira com o PostgreSQL descartável e faz requisições pelo MockMvc, passando pela segurança, pelos controllers, pelos services e pelo banco | Cadastro e login, tokens adulterados ou vencidos, permissões de cada papel, checkout com cupom e rollback, pagamento e envio |
| Concorrência | Dispara compras e movimentos de estoque ao mesmo tempo, em threads separadas | Dois clientes comprando a última unidade; cinco clientes disputando três unidades |

Os testes ficam em [`backend/src/test/`](backend/src/test/java/com/leonycosta/packapi), nos mesmos pacotes do código que testam. A base comum, com a configuração do banco descartável e atalhos para montar os dados, fica em `support/`.

Eles também rodam sozinhos a cada envio ao GitHub (ver [CI/CD](#cicd)).

## Frontend: loja PACK

A loja fica em [`frontend/`](frontend/), feita com **TanStack Start** (React 19 com renderização no servidor), TanStack Router e Query, Tailwind CSS 4 e GSAP. Tem a loja completa, a compra (carrinho, cupom e checkout), a área do cliente e o painel administrativo. O `npm run dev` usa a API local e o build de produção usa a API do Cloud Run (cada modo tem o seu `.env`); o `npm run dev:demo` usa só dados de demonstração. Com a API, o catálogo, o login (cliente e equipe), a área do cliente, a newsletter, o carrinho e o checkout vêm dela pelo servidor do frontend (o navegador nunca chama a API direto nem vê o token, que fica num cookie `httpOnly`), e o site mostra avisos de "em breve" enquanto o banco estiver vazio. O painel da equipe também, com as abas pelas permissões do papel e as fotos dos produtos num bucket do Cloud Storage.

**Visual:** preto e branco, com Anton nos títulos e um laranja só nos detalhes.

- **Abertura e topo da home:** a home abre com um pré-loader que termina na foto em tela cheia, com o nome PACK, os cards da coleção e do último drop, a data e as promoções ativas nas laterais.
- **Menu solto:** fica por cima de todas as páginas, some ao rolar para baixo e volta ao rolar para cima. O Suporte abre ao passar o mouse.
- **Páginas lado a lado:** Home, Catálogo, Contato, Tamanhos, FAQ e Área do cliente ficam numa fila. Trocar de página arrasta a tela para o lado, e o menu fica parado na frente (View Transitions).
- **Páginas internas:** todas seguem o mesmo topo escuro, com o título grande numerado e o conteúdo centralizado embaixo.
- **Último drop:** as peças correm para o lado com a rolagem (GSAP ScrollTrigger).
- **Carrinho, busca e Suporte:** abrem e fecham com animação.

Para rodar (precisa do Node.js 22 ou mais novo):

```bash
cd frontend
npm install
npm run dev        # http://localhost:3000, com a API local (suba antes, em backend/: docker compose up -d)
npm run dev:demo   # só com os dados de demonstração
npm test           # 50 testes (Vitest)
```

O site é publicado na **Cloudflare Workers** (Worker `pack-loja`), automaticamente a cada envio para a `main` (ver [Publicação](frontend/README.md#publicação-cloudflare)).

Tudo sobre o frontend (páginas, visual, organização, como o código funciona e a publicação) está em **[`frontend/README.md`](frontend/README.md)**.

## CI/CD

A cada envio ao GitHub, o **GitHub Actions** roda os testes da API e do site, monta a imagem Docker e procura falhas de segurança no código (CodeQL) e na imagem (Trivy). Se tudo passa e o envio é para a `main`, ele publica a API nova no Google Cloud Run e o site novo na Cloudflare (CD). Se um teste falha, aquela parte não é publicada.

Como o pipeline funciona, passo a passo, está em **[`.github/workflows/README.md`](.github/workflows/README.md)**.

## Documentação

O [`arquitetura.svg`](arquitetura.svg) mostra o projeto inteiro numa imagem, separando o que é código da Pack (site, API e disjuntor) do que é serviço contratado: a nuvem onde cada parte roda (Cloudflare e Google Cloud), os serviços terceirizados (Neon, Melhor Envio, Resend) e as ferramentas de desenvolvimento e deploy, com as ligações entre eles.

O [`SEGURANCA.md`](SEGURANCA.md) junta tudo o que protege a aplicação, do navegador à infraestrutura: cada ataque barrado, a defesa e onde ela está no código, além dos limites conhecidos.

O [`AGENTS.md`](AGENTS.md) guarda o contexto para uma IA continuar o trabalho: decisões e o porquê de cada uma, armadilhas, estado atual e próximos passos.

O frontend tem a própria documentação no [`frontend/README.md`](frontend/README.md), com os diagramas em [`frontend/docs/`](frontend/docs/), gerados a partir do próprio código:

- [`estrutura-pastas.svg`](frontend/docs/estrutura-pastas.svg): as pastas e o que fica em cada uma.
- [`rotas.svg`](frontend/docs/rotas.svg): cada página, com a URL, o arquivo, o que mostra e de onde vêm os dados.
- [`fluxo.svg`](frontend/docs/fluxo.svg): o código de uma compra, etapa por etapa, com os erros possíveis.

Diagramas do backend em [`backend/docs/`](backend/docs/), gerados a partir do próprio código:

- [`erd.svg`](backend/docs/erd.svg): diagrama entidade-relacionamento.
- [`estrutura-pacotes.svg`](backend/docs/estrutura-pacotes.svg) e [`estrutura-pastas.svg`](backend/docs/estrutura-pastas.svg): organização do código.
- [`rotas.svg`](backend/docs/rotas.svg): cada endpoint da API, com quem pode acessar (público, dono ou a permissão do papel) e o que faz.
- [`fluxo.svg`](backend/docs/fluxo.svg): como o código funciona, seguindo uma requisição real (adicionar um item ao carrinho) pelo código de cada etapa: limite por IP, segurança, controller, service, repository e a resposta, com os erros possíveis em cada uma.

## Próximos passos

- [x] Documentação OpenAPI / Swagger
- [x] Testes automatizados (unidade, integração e concorrência)
- [x] Docker e Docker Compose
- [x] CI/CD com GitHub Actions
- [x] Produção no Google Cloud Run + Neon, com limitadores de custo e disjuntor
- [x] Frontend (TanStack Start / React 19), com dados de demonstração
- [x] Ligar o frontend à API: catálogo, login, área do cliente, carrinho, checkout, painel e o IP real do visitante (ver [Ligação com a Pack API](frontend/README.md#ligação-com-a-pack-api))
- [x] Publicar o site na Cloudflare Workers, com deploy automático (ver [Publicação](frontend/README.md#publicação-cloudflare))
- [x] Produtos da demonstração cadastrados na produção, todos esgotados (estoque 0) para a loja ficar completa sem receber pedidos
- [x] E-mails pelo Resend: boas-vindas, recuperação de senha e avisos do pedido (ver [O que a API faz](#o-que-a-api-faz))
- [x] Favicon, imagem de compartilhamento, endereço oficial de cada página, dados da peça para o Google, `robots.txt` e `sitemap.xml` (ver [Buscadores e compartilhamento](frontend/README.md#buscadores-e-compartilhamento))
- [x] Frete real pelo Melhor Envio, com peso e medidas da embalagem de cada produto (ver [O que a API faz](#o-que-a-api-faz)), hoje com o sandbox
- [ ] **Próximo:** Melhor Envio de produção (token da conta real, `MELHOR_ENVIO_URL` e o CEP de origem, etapa `frete` do [setup.sh](google-cloud/gcloud-cli-scripts/setup.sh))
- [ ] **Depois:** etiqueta pelo Melhor Envio: um botão no painel compra a etiqueta e preenche o rastreio do envio
- [ ] **Ao abrir a loja de verdade:** trocar as peças da demonstração pelas reais (com peso, medidas e estoque), revisar os textos e ligar o domínio próprio, também no Resend (ver [Pendências do site](frontend/README.md#pendências))
- [x] **Pagamento pelo Mercado Pago** (Checkout Pro), com aviso assinado, estorno e cancelamento dos pedidos não pagos no prazo (ver [O que a API faz](#o-que-a-api-faz)). Na produção com o token de produção e o webhook (etapa `pagamento` do [setup.sh](google-cloud/gcloud-cli-scripts/setup.sh))
- [x] Migrações do banco com Flyway, no lugar do `ddl-auto=update` (ver [Migrações do banco (Flyway)](#migrações-do-banco-flyway))
- [ ] Cloud Armor na frente da API, para barrar ataques de volume antes do Cloud Run

### Migrações do banco (Flyway)

A estrutura do banco muda só por **migrações**: arquivos SQL numerados em [`backend/src/main/resources/db/migration`](backend/src/main/resources/db/migration), que ficam no git e passam pelo PR como qualquer código. Na partida, antes do Hibernate, o Flyway roda os que aquele banco ainda não recebeu, em ordem, e registra cada um na tabela `flyway_schema_history` (com data e checksum). O Hibernate só confere (`ddl-auto=validate`): se uma `@Entity` não bater com o banco, a API não sobe e diz o que falta, em vez de mudar o banco sozinha.

- **`V1__estrutura_inicial.sql`:** o banco como ele era quando o projeto deixou o `ddl-auto=update` (tabelas, chaves, as regras dos enums, a extensão `pg_trgm` e o índice da busca por nome). Num banco vazio (os testes, um banco novo), ela cria tudo.
- **Produção:** o Neon já tinha essa estrutura. Com `spring.flyway.baseline-on-migrate`, a primeira subida marca o banco como "já na versão 1" sem rodar a V1 nem tocar nos dados, e daí em diante ele recebe só as migrações seguintes. O mesmo vale para um banco local antigo.
- **Testes:** o Testcontainers sobe um PostgreSQL vazio e o Flyway roda todas as migrações. O `RegrasDosEnumsTest` compara cada regra do banco com os valores do enum Java: um valor novo num enum sem a migração correspondente quebra o teste, e não a produção. O `IndiceDaBuscaPorNomeTest` confere que a busca usa o índice da V1.

**Para mudar o banco:**

1. Crie o próximo arquivo, `V2__o_que_muda.sql` (o número é a ordem; o texto depois de `__` é só a descrição), com o SQL da mudança: `ALTER TABLE`, `CREATE INDEX`, um `UPDATE` para preencher uma coluna nova...
2. Mude a `@Entity` no mesmo commit. Se os dois não baterem, os testes falham (o `validate` roda neles também).
3. Um valor novo num enum: a migração troca a regra (`ALTER TABLE ... DROP CONSTRAINT ...; ADD CONSTRAINT ... CHECK (... IN (...))`). Uma coluna de enum nova: inclua a regra dela no `RegrasDosEnumsTest`.

**Cuidados:**

- **Uma migração que já rodou nunca é editada:** o Flyway confere o checksum, e a API não sobe. Um erro se corrige com uma migração nova (a versão grátis do Flyway não desfaz migrações).
- **Uma migração pesada atrasa a partida:** ela roda antes de a API atender. Numa tabela grande, prefira mudanças que não reescrevem a tabela inteira.
- **Antes de uma migração que apaga ou reescreve dados:** confira a restauração do Neon a um ponto no tempo, que serve de backup.

### Por que usar o Cloud Armor

O limite geral por IP roda **dentro** da API. Quando ele recusa uma requisição, o Cloud Run já a recebeu e já a contou na cota grátis, que é de 2 milhões de requisições por mês:

```
hoje:         atacante ──► Cloud Run (conta a requisição) ──► LimitePorIp ──► 429
                                 └─ cota grátis gasta → o disjuntor tira a API do ar

com o Armor:  atacante ──► balanceador + Cloud Armor ──► 429   (não chega ao Cloud Run)
              visitante ──► balanceador + Cloud Armor ──► Cloud Run ──► API
```

Hoje, um IP insistente consegue gastar a cota em alguns dias, e muitos IPs juntos em poucas horas. A API não fica mais cara, porque o disjuntor a desliga antes. Mas fica fora do ar: o ataque troca a conta por indisponibilidade.

O **Cloud Armor** é o firewall do Google. Ele fica num balanceador de carga na frente do Cloud Run e barra a requisição ali, antes de ela chegar à API e antes de ela contar na cota.

O que ele traz:
- **limite por IP na borda**, com bloqueio temporário de quem insiste (*rate-based ban*);
- **regras prontas contra ataques conhecidos**, como injeção de SQL e XSS;
- **bloqueio por país ou por lista de IPs**.

Plano:
1. Criar um **balanceador de carga externo** (Application Load Balancer) com um *serverless NEG* apontando para o serviço `pack-api`. Ele precisa de um certificado HTTPS, então de um domínio próprio.
2. Mudar o acesso ao Cloud Run (*ingress*) para `internal-and-cloud-load-balancing`. Assim o endereço `run.app` deixa de aceitar acesso direto, e ninguém dá a volta no Armor.
3. Criar uma política do Cloud Armor com a regra de limite por IP e as regras prontas, e ligá-la ao balanceador.
4. Manter o `LimitePorIp` como segunda camada.
5. Ajustar o disjuntor e o orçamento, que passam a ter um custo fixo.

**Por que não está feito:** custa dinheiro todo mês. O balanceador custa por volta de US$ 18 por mês, e o Cloud Armor cobra por política, por regra e por milhão de requisições (valores aproximados: conferir a tabela de preços do Google). Isso não cabe na proposta de custo zero do projeto. Vale fazer quando a API tiver uso real.

## Autor

**Leony Costa**
