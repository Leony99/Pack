# AGENTS.md

Contexto para uma IA continuar o trabalho no Pack. Não repete o [README](README.md): aponta para ele e guarda o que não está lá (decisões, armadilhas, estado).

## O projeto

Loja de roupas fictícia, feita como portfólio para vagas de backend Java júnior. É um monorepo:

- **API:** Spring Boot 4 e Java 21, no Google Cloud Run.
- **Banco:** PostgreSQL no Neon.
- **Site:** TanStack Start e React 19, na Cloudflare Workers.

Tudo em produção, com deploy automático pelo GitHub Actions. Visão completa no [README](README.md).

## Como se orientar

| Para entender | Leia |
|---|---|
| O projeto: as partes, o resumo de cada uma, CI/CD e próximos passos | [README.md](README.md) |
| A API: regras de negócio, segurança, como rodar, testes, Flyway, Cloud Armor | [backend/README.md](backend/README.md) |
| Segurança: cada ataque barrado, a defesa, onde está e os limites conhecidos | [docs/SEGURANCA.md](docs/SEGURANCA.md). Atualize-o quando mudar uma proteção |
| O site: ligação com a API (BFF), publicação na Cloudflare, SEO, pendências | [frontend/README.md](frontend/README.md) |
| Produção no Google Cloud: scripts, disjuntor de custos, Neon, despertador | [google-cloud/README.md](google-cloud/README.md), [docs/FERRAMENTAS.md](docs/FERRAMENTAS.md) |
| CI/CD: ordem dos jobs, segredos, variáveis | [.github/workflows/README.md](.github/workflows/README.md) |
| O projeto inteiro numa imagem: o que roda onde, os serviços e as integrações | [docs/arquitetura.svg](docs/arquitetura.svg) |
| Código, tabelas, rotas, fluxo | `docs/backend/*.svg` e `docs/frontend/*.svg`. Esses SVGs são gerados por scripts na pasta `geradores/` ao lado deles (`docs/<parte>/geradores/`), fora do git: mude o gerador e gere de novo, não edite o SVG à mão. O `docs/arquitetura.svg` é a exceção: não tem gerador e se edita direto no arquivo. Mudou um serviço, uma integração ou um recurso da produção, atualize-o também |

**Onde fica cada documento:** na raiz, só o `README.md` e este `AGENTS.md`; em cada parte (`backend/`, `frontend/`, `google-cloud/`, `.github/workflows/`), só o README dela; todo o resto em `docs/`. Os textos (`.md`: `SEGURANCA.md`, `FERRAMENTAS.md`, com uma seção por parte) e o `arquitetura.svg` são do projeto inteiro e ficam direto em `docs/`; os diagramas de uma parte ficam em `docs/<parte>/`, com os geradores. Não há pasta `docs/` dentro das partes. Documento novo segue a mesma regra. Os READMEs são curtos e diretos (decisão do dono, 2026-12-04): o que é, como rodar, como funciona em linhas gerais e os links. Detalhe de implementação fica no código, nos diagramas e aqui, não no README.

## Decisões e o porquê

- **Custo zero:** Cloud Run, Neon e Cloudflare, todos nos planos grátis. Um disjuntor tira a API do ar se a conta passar do orçamento.
  - Cloud Armor e domínio próprio ficaram de fora por custarem todo mês.
- **API acordada sem acordar o banco:** o Cloud Scheduler chama `/actuator/health/liveness` a cada 12 min, e essa rota não consulta o banco.
  - A `/actuator/health` completa acordaria o Neon e gastaria a cota de horas dele.
- **BFF:** o servidor do site chama a API e manda o IP do visitante num cabeçalho, junto com a chave `BFF_CHAVE` (no Cloudflare, `PACK_BFF_CHAVE`).
  - Sem isso, todos os visitantes dividiriam o limite por IP do servidor.
  - A chave precisa ser igual nos dois lados.
- **Flyway:** desde o PR #9, a estrutura do banco muda só por migração (`V2__...sql`), com `ddl-auto=validate`.
  - Produção entrou por `baseline-on-migrate`, na versão 1.
- **Estoque só muda por movimento** (entrada, saída ou ajuste), que fica registrado no histórico. Editar a variante não mexe no estoque.
- **Produto nasce inativo:** com pedido, ele é desativado, e não apagado.
- **Pagamento pelo Mercado Pago, Checkout Pro** (o cliente paga na página dele): escolhido por ter Pix nativo, funcionar com CPF e ser o mais usado no Brasil. Checkout Pro, e não o formulário dentro do site, por ser menos código e não passar dado de cartão pelo site; a API é a mesma, dá para trocar depois.
  - O aviso (webhook) só diz "mudou": a API consulta o pagamento no Mercado Pago e decide em `PaymentService.sincronizar` (valor, moeda, repetição, pedido já cancelado → estorno).
  - Prazo de 30 min para pagar (+10 de folga) e cancelamento automático (`PrazoDePagamento`), rodando no começo das chamadas `/api/v1/**`, sem tarefa agendada: uma tarefa acordaria o Neon. O cliente escolhe Pix ou cartão no checkout, e a página do Mercado Pago mostra só aquele (boleto não, porque leva dias).
  - Sem `MERCADO_PAGO_TOKEN`, continua a aprovação simulada (a loja de demonstração).
- **Frete pelo Melhor Envio:** o preço vem do peso e das medidas da embalagem do produto (uma embalagem por produto, não por variante: entre PP e GG quase não muda).
  - O checkout manda o id do serviço (1 = PAC, 2 = SEDEX...) e o preço que o cliente viu (`freteValor`). A API refaz a cotação e recusa o pedido se o preço mudou ("O frete mudou para..."), para ninguém pagar um frete que não viu; o site então recalcula. O `freteValor` só confere, nunca define o preço.
  - Sem token, ou com o Melhor Envio fora do ar, o frete sai da tabela por região (`FretePorTabela`), para a loja não parar. A cotação da reserva volta marcada (`Cotacao.daReserva`) e não é guardada no cache de 10 min, para a loja voltar ao preço real logo.
  - Sem disjuntor, por escolha do dono: um disjuntor mandaria vários clientes para o preço da tabela durante 1 min. O dono prefere que cada cálculo tente o Melhor Envio, mesmo esperando até 5 s.
  - A opção mais barata é grátis a partir de R$ 200 em produtos.
  - Prazo: o do Melhor Envio mais 2 dias de separação, somados pela API (`ComDiasDeSeparacao`, `FRETE_DIAS_SEPARACAO`), também na tabela de reserva. O dono não achou os "dias adicionais" no painel do Melhor Envio; na API, a regra não depende da plataforma.
- **Etiqueta pelo painel (Melhor Envio), PR #15:** `POST /orders/{id}/etiqueta` refaz a cotação só do serviço escolhido (o pedido guarda o id dele em `frete_servico`; pedido antigo acha pelo nome), põe uma etiqueta no carrinho por caixa que o Melhor Envio monta, compra com o saldo e gera. Sem nota fiscal: `non_commercial`, com declaração de conteúdo.
  - Status por consulta, não por webhook: o webhook do Melhor Envio só existe para aplicativo OAuth, com token que vence em 30 dias. O `RastreioDasEtiquetas` confere no começo das chamadas (no máximo a cada 30 min, sem tarefa agendada, como o `PrazoDePagamento`), e o painel confere ao abrir o pedido. Postada → DESPACHADO com o rastreio; todas entregues → ENTREGUE; problema na entrega fica com a equipe.
  - CPF de quem recebe exigido no checkout (a declaração de conteúdo vai para a Sefaz), guardado na conta e copiado no pedido (`cliente_cpf`). Remetente nas variáveis `REMETENTE_*`, hoje com o CPF do dono; CNPJ ao abrir a loja (o código já manda 14 números como `company_document`).
  - O link do PDF é pedido no modo público e não é guardado: cada "imprimir" pede um novo. No sandbox, esse link cai no login do Melhor Envio mesmo assim (o PDF em si sai por `/api/v2/me/imprimir/pdf/{id}`, rota fora da documentação). O dono decidiu deixar como está (2026-12-05): na produção, quem imprime fica logado no Melhor Envio. Cancelar o pedido cancela a etiqueta não postada antes do estorno; se não der, nada muda.
  - Não há rota de saldo da carteira no Melhor Envio: sem saldo, a compra falha com a mensagem dele.
- **Visual do site:**
  - preto e branco, com laranja só nos detalhes;
  - o dono prefere o original com melhorias pontuais a um redesign completo.

## Regras e armadilhas

- **Git:**
  - antes de mexer no git, perguntar ao dono a branch e o jeito de commitar;
  - nunca dar push nem merge sem pedido;
  - PR "com tudo junto" = squash merge.
- **Segredos:** `backend/.env.prod` (admin e chaves de produção) e os segredos da Cloudflare e do GitHub nunca são impressos nem commitados. Os arquivos `.env.*` estão no `.gitignore`.
- **Mudar a produção pela API:** com o admin de produção do `.env.prod`, por script, com cerca de 700 ms entre as chamadas. O limite é de 120 requisições por minuto por IP.
- **Windows:**
  - `autocrlf=true`, por isso o Prettier usa `endOfLine: auto`;
  - no Git Bash, `MSYS_NO_PATHCONV=1` evita que caminhos como `/repos/...` virem caminhos do Windows. Pegar o SHA do git antes de exportar essa variável.
- **wrangler:** a `compatibility_date` do `frontend/wrangler.jsonc` não pode passar da data que a versão fixada do wrangler suporta, senão o `wrangler dev` não sobe.
- **Docker:** `docker compose stop`, nunca `down`.
- **Ferramentas temporárias:** nada fica instalado. Ferramentas de uso único (ex.: `playwright-core` para fotografar telas) ficam fora do projeto e são removidas depois.
- **E-mails:** saem pelo `EnvioDeEmail` (Resend com `RESEND_API_KEY`; sem ela, no log).
  - Avisos do pedido: o `OrderService` publica `PedidoMudou` em toda mudança de status (`aplicarStatus`) e no checkout, e o `EmailsDoPedido` envia depois do commit. Um status novo não precisa de código no envio, só de texto no `ModelosDeEmail`.
  - Boas-vindas: o `AuthService.register` publica `ContaCriada`, e o `EmailDeBoasVindas` envia depois do commit.
  - Nos testes, quem conta e-mails de um cliente filtra pelo assunto, porque todo `novoCliente()` também recebe o de boas-vindas.
  - Newsletter: a lista de inscritos existe (`newsletter_inscritos`), mas ainda não há envio. Só faz sentido com o domínio verificado no Resend.
  - Envio síncrono de propósito: no Cloud Run, a CPU só fica ligada durante a requisição.
  - Nunca logar o conteúdo do e-mail na produção (tem o link de nova senha).
- **CSP:** as páginas só rodam scripts com o _nonce_ da resposta (`src/start.ts`, `src/lib/csp.ts`).
  - Um endereço de fora novo (fontes, imagens, um script de terceiros) precisa entrar na lista do `csp.ts`, senão o navegador bloqueia.
  - `onclick="..."` e `<script>` escritos à mão no HTML também são bloqueados.
  - O `@tanstack/start-client-core` fica na mesma versão que o `@tanstack/react-start` usa. Importar o `getGlobalStartContext` pelo `@tanstack/react-start` quebra o build (importação circular).
  - O `router.tsx` só carrega esse pacote no servidor (import dinâmico com `import.meta.env.SSR`), e o `vite.config.ts` o tira do `optimizeDeps`. Sem isso, o `npm run dev` quebra no navegador (`AsyncLocalStorage is not a constructor`). O build de produção não usa esse pré-empacotamento.
- **Checkout e endereço:** o endereço digitado é salvo na conta (`saveAddress`) antes do pedido, numa chamada própria, e a tela guarda o id. O `finalizarPedidoNaApi` só aceita `addressId`. Juntar os dois de novo faria o endereço duplicar quando o pedido é recusado.
- **vitest no Windows:** rodar com o caminho em `C:\` maiúsculo. Com `c:\` (o terminal do VS Code às vezes abre assim), todos os testes falham com "Cannot read properties of undefined (reading 'config')"; não é preciso reinstalar nada.
- **Pagamento nos testes:** o `IntegrationTest` força o token e a chave do webhook do Mercado Pago vazios (o `.env` pode ter os dois). O `PagamentoPeloMercadoPagoTest` usa um gateway de mentira e sobe outra aplicação, com outro banco: por isso o token do admin fica guardado por aplicação (`tokensDoAdmin`), e não numa variável só.
- **Pagamento na prática:** localmente o aviso do Mercado Pago não chega (sem endereço público); a página do pedido confere o pagamento na volta (`/payment/conferir`). A equipe não aprova no painel pagamento do Mercado Pago, só os `OUTRO`. O `backend/.env` tem a credencial de teste (começa com `APP_USR-`, como a de produção) e o `.env.prod`, a de produção. No teste, o Mercado Pago recusa misturar conta de teste com conta real ("Uma das partes... é de teste"). Para evitar isso: pagar logado com um comprador de teste (painel → Contas de teste), com um cliente da loja cujo e-mail não tenha conta no Mercado Pago (a API manda o e-mail do cliente), e o cartão de teste com titular `APRO`.
- **CPF nos testes:** o `novoCliente()` já salva um CPF válido na conta (o checkout exige); para testar sem, `novoClienteSemCpf()`. O `EtiquetaPeloPainelTest` usa um Melhor Envio de mentira; o cliente HTTP tem o `EtiquetaPeloMelhorEnvioTest`.
- **Token do Melhor Envio:** os do `.env` (sandbox) e do `.env.prod` (produção) têm as permissões da etiqueta: cart-read, cart-write, shipping-calculate, shipping-checkout, shipping-generate, shipping-print, shipping-tracking e shipping-cancel. Sem orders-read nem users-read, `/me/orders/{id}`, `/me` e `/me/balance` dão 403: a situação da etiqueta se vê pelo `/shipment/tracking`.
- **Melhor Envio na prática (visto no sandbox, 2026-12-05):** cotação de um serviço só volta como objeto, e não como lista; a geração e o cancelamento são assíncronos (o rastreio pode mostrar `released` por alguns segundos depois de cancelada); o cancelamento responde 200 mesmo quando não cancela, por isso a API só aceita `"canceled": true`. No sandbox, a rota da loja para o Rio não tem PAC: o serviço vem da cotação, não do id fixo. Para testar no computador: a API com `MERCADO_PAGO_TOKEN=` e `RESEND_API_KEY=` vazios no ambiente (pagamento aprovado pelo painel, e-mails no log).
- **Frete nos testes:** sem token, a API usa a tabela por região (PAC id "1", SEDEX id "2"), com os 2 dias de separação no prazo. O `IntegrationTest` força o token do Melhor Envio e a chave do Resend vazios: o `spring.config.import` lê o `backend/.env`, e sem isso os testes cotariam no sandbox e mandariam e-mails de verdade. Produto criado em teste precisa de `pesoGramas`, `alturaCm`, `larguraCm` e `comprimentoCm`, e um `INSERT` direto em `products` também.
- **Layout no celular:**
  - grids com conteúdo largo precisam de `minmax(0,1fr)`;
  - inputs em flex precisam de `min-w-0`;
  - o card de produto usa *container query* (`@max-[250px]`) para o card estreito.

## Estado atual

- A API, o site e o CI/CD estão no ar e verdes.
  - Site: `https://pack-loja.pack-frontend.workers.dev`
  - API: `https://pack-api-872578691493.southamerica-east1.run.app`
- **Produção tem as 10 peças da demonstração**, com fotos, tamanhos PP–GG, cores e as coleções `drop 02` e `essentials`.
  - **Todo o estoque está em 0, de propósito:** a loja fica completa para mostrar, mas ninguém consegue comprar.
  - O ajuste ficou no histórico com o motivo "Loja de demonstração".
  - Para vender de novo: uma ENTRADA por variante, pelo painel ou pela API.
- O drop em destaque da home é o `essentials`, a coleção da peça mais nova.
- **Melhor Envio de produção ligado** (etapa `frete`, revisões `pack-api-00045` e `-00046`, 2026-12-05): a cotação do site vem do Melhor Envio (PAC, SEDEX, .Package e .Com; Mini Envios indisponível) e o GERAR ETIQUETA está ativo. Testado sem custo: cotação pela API, grátis acima de R$ 200, e a etiqueta entrando e saindo do carrinho com o remetente aceito.
- **Pagamento de produção ligado:** token de produção do Mercado Pago e assinatura do webhook nos segredos `pack-mercado-pago-token` e `pack-mercado-pago-webhook`; webhook (modo produtivo, evento Pagamentos) cadastrado no painel apontando para `<API>/api/v1/pagamentos/mercado-pago`. Testado sem custo em 2026-12-05: aviso sem assinatura ou com assinatura errada → 401; assinado → a API consulta o Mercado Pago com o token; o link do Checkout Pro é criado. Como o estoque está em 0, ninguém compra e não há cobrança.

## Próximos passos

Combinados com o dono, nesta ordem:

1. **Chave Pix no Mercado Pago (o dono faz):** a conta não lista o Pix entre os meios de pagamento (`/v1/payment_methods`, 2026-12-05: só cartões, saldo e boleto). O provável motivo é a conta não ter chave Pix cadastrada; o dono cadastra no app do Mercado Pago, e depois é conferir de novo. Até lá, quem escolher Pix no checkout provavelmente não consegue pagar (não testado, porque o estoque está em 0).

Pendente, sem data: a compra de teste do pagamento no computador (comprador de teste do Mercado Pago e cliente da loja com e-mail sem conta lá, ver "Pagamento na prática").

**Ao abrir a loja de verdade**, decidido pelo dono, tudo junto:
- as 10 peças da demonstração são apagadas e entram as reais, já com o peso e as medidas da embalagem e o estoque. Por isso não vale ajustar o peso nem repor o estoque das peças de hoje;
- revisar os textos de demonstração (FAQ, termos, privacidade, promoções da home);
- domínio próprio: verificar no Resend (e trocar `EMAIL_REMETENTE`) e trocar o endereço do site no `SITE_URL` de `frontend/src/lib/metadata.ts`, no `frontend/public/robots.txt` e no `SITE_URL` da API;
- testar o fluxo de uma compra real na produção;
- todos os dados do remetente da etiqueta (`REMETENTE_*` no `.env.prod`, etapa `frete`): o CNPJ no lugar do CPF do dono, o telefone (hoje o de exemplo) e o endereço. O dono edita tudo junto; conferir se passa a precisar de nota fiscal.

A lista completa está em [frontend/README.md#pendências](frontend/README.md#pendências).

## Mudanças importantes recentes

- **2026-12-05:** fontes (Anton e Inter) pelo pacote `@fontsource`, servidas pelo próprio site, no lugar do Google Fonts: mesmo visual, uma chamada de fora a menos e a CSP fechada em `'self'` para estilos e fontes. O Google Fonts saiu do `arquitetura.svg`. O `setup.sh` passou a levar o `FRETE_DIAS_SEPARACAO` do `.env.prod`.
- **2026-12-05:** consertos achados na compra de teste: o checkout preenche nome e e-mail da conta mesmo quando a sessão chega depois (antes ficavam vazios, e o navegador barrava o envio sem aviso visível) e repete, ao lado do botão, o campo que o navegador barrou; no painel, o resultado de uma ação no pedido aparece abaixo do bloco do botão clicado; a recusa do Melhor Envio que vem em `error` (ex.: remetente e destinatário no mesmo CEP) chega à equipe.
- **2026-12-05:** Melhor Envio de produção ligado (etapa `frete`). Achado nos testes: a conta do Mercado Pago de produção não oferece Pix.
- **2026-12-05:** etiqueta do Melhor Envio pelo painel mesclada na `main` (PR #15, squash) e no ar; checkout sem os textos de pagamento simulado.
- **2026-12-04:** etiqueta do Melhor Envio pelo painel (testada no sandbox em 2026-12-05, quando foram consertados a cotação de um serviço só e a conferência do cancelamento): compra, impressão, rastreio por consulta e cancelamento junto com o pedido. CPF de quem recebe no checkout e na conta (migração V5, que também guarda `frete_servico` no pedido e `etiqueta_ids` no envio). Remetente em `REMETENTE_*`, na etapa `frete` do `setup.sh`.
- **2026-12-04:** documentação reunida em `docs/` na raiz (decisão do dono): `SEGURANCA.md`, `arquitetura.svg`, os diagramas de `backend/docs` e `frontend/docs` (agora `docs/backend` e `docs/frontend`, com os geradores) e o `FERRAMENTAS.md`, que virou do projeto inteiro (`docs/FERRAMENTAS.md`, uma seção por parte; hoje só o `gcloud` da produção). Ficaram fora só os READMEs e este arquivo. A explicação da API saiu do README da raiz para o `backend/README.md` (a raiz ficou com o resumo de cada parte). O "P" do favicon passou a ser o da Anton, a fonte do "PACK" do site.
- **2026-12-04:** favicon ("P." branco sobre preto, com o ponto laranja), imagem de compartilhamento (`public/og.png`, "PACK."), canonical e `og:url` em todas as páginas (`headDoSite`, pelo `__root`), prévia e dados estruturados da peça na página de produto, `robots.txt` e `/sitemap.xml` (rota de servidor com as peças e coleções da API). Os ícones e o `og.png` não têm gerador no projeto: ficam prontos na `public/`.
- **2026-12-04:** pagamento ligado na produção (etapa `pagamento` do `setup.sh`, revisão `pack-api-00039`) e mesclado na `main`. A produção não tinha nenhum pedido, então o cancelamento por prazo não mexeu em nada. As credenciais de teste das aplicações novas também começam com `APP_USR-`: o código não depende do prefixo para funcionar.
- **2026-12-02:** pagamento pelo Mercado Pago: Checkout Pro, aviso assinado em `POST /api/v1/pagamentos/mercado-pago`, conferência na volta, estorno ao cancelar, cancelamento dos pedidos não pagos em 30 min, migração V4 (`payments.gateway_id`). Diagrama de arquitetura na raiz (`arquitetura.svg`, sem gerador).
- **2026-12-02:** frete (branch `frete`): a cotação da reserva não é mais guardada, e o checkout manda o preço visto (`freteValor`) para a API recusar se mudou. O checkout salva o endereço digitado antes do pedido, para não duplicar na nova tentativa. Prazo com 2 dias de separação somados pela API. Testado contra o sandbox do Melhor Envio (token no `.env` e no `.env.prod`).
- **2026-12-01:** frete pelo Melhor Envio (branch `frete`): produto com peso e medidas (migração V3, campos no painel), `POST /frete` com as peças, `frete_tipo` do pedido virou texto livre (serviço) com `frete_transportadora`. Também: `apk upgrade` no Dockerfile, porque o Trivy barrou o deploy por uma CVE do OpenSSL na imagem base.
- **2026-12-01:** e-mail de boas-vindas no cadastro do cliente.
- **2026-12-01:** e-mails pelo Resend no ar (PR #12): recuperação de senha (token com hash no banco, migração V2) e avisos do pedido por evento depois da gravação. Chave no segredo `pack-resend-chave` (etapa `emails` do `setup.sh`). O alerta `java/sensitive-log` do CodeQL no `EnvioNoLog` foi dispensado com justificativa (ver `SEGURANCA.md`). Também consertado o `npm run dev`, que a CSP tinha quebrado.
- **2026-11-30:** CSP completa no site, com _nonce_ por resposta, e o `SEGURANCA.md` na raiz (branch `csp`).
- **2026-11-30:** estoque de produção zerado (todas as peças esgotadas) e criado este `AGENTS.md`.
- **2026-11-19:** cards alinhados pelo topo no drop em destaque. O nome longo quebra linha ao lado do preço, em vez de empurrar o preço para baixo.
- **2026-11-19:** consertos do site no celular:
  - a home usa a mesma foto do computador;
  - o título do drop diminui para nomes longos;
  - o "ADICIONAR" vira ícone no card estreito;
  - a página de produto não tem mais rolagem lateral.
- **2026-11-19:** 10 produtos da demonstração cadastrados na produção, pela API.

O Ward, um monitor de arquitetura das aplicações, é um projeto separado, em `Projects/Ward`. Não é desenvolvido aqui.
