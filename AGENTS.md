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
| A API: regras de negócio, segurança, como rodar, Flyway, Cloud Armor | [README.md](README.md) |
| Segurança: cada ataque barrado, a defesa, onde está e os limites conhecidos | [SEGURANCA.md](SEGURANCA.md). Atualize-o quando mudar uma proteção |
| O site: ligação com a API (BFF), publicação na Cloudflare, pendências | [frontend/README.md](frontend/README.md) |
| Produção no Google Cloud: scripts, disjuntor de custos, Neon, despertador | [google-cloud/README.md](google-cloud/README.md), [google-cloud/FERRAMENTAS.md](google-cloud/FERRAMENTAS.md) |
| CI/CD: ordem dos jobs, segredos, variáveis | [.github/workflows/README.md](.github/workflows/README.md) |
| Código, tabelas, rotas, fluxo | `backend/docs/*.svg` e `frontend/docs/*.svg`. São gerados por scripts em `docs/geradores/`: mude o gerador e gere de novo, não edite o SVG à mão |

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
- **Pagamento e frete provisórios:** o pagamento é aprovado na hora (simulado) e o frete vem de uma tabela por região do CEP. Serão trocados por serviços reais.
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

## Próximos passos

Combinados com o dono, nesta ordem:

1. **Frete real:** Melhor Envio ou Correios. Os produtos passam a precisar de peso e medidas.
2. **Pagamento real:** Mercado Pago, Stripe ou Pagar.me, com webhook avisando a API.

Depois: favicon, SEO e compartilhamento, revisão dos textos de demonstração. A lista completa está em [frontend/README.md#pendências](frontend/README.md#pendências).

**Antes de abrir a loja para vender:** domínio próprio verificado no Resend (sem ele, os e-mails só chegam ao dono da conta do Resend; depois, trocar `EMAIL_REMETENTE`), repor o estoque, pagamento e frete reais.

## Mudanças importantes recentes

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
- **2026-11-18:** site publicado na Cloudflare Workers, com deploy automático depois dos testes (PR #10).
- **2026-11-18:** Flyway no lugar do `ddl-auto=update` (PR #9). A estrutura de produção foi conferida e é igual à V1.
- **2026-11-12:** frontend mesclado na `main` (PR #5) e depois ligado à API de ponta a ponta.
- **2026-11-07:** correções de segurança da API (PRs #1 e #3): limite por IP, limite de tentativas, IP real via BFF.

O Ward, um monitor de arquitetura das aplicações, é um projeto separado, em `Projects/Ward`. Não é desenvolvido aqui.
