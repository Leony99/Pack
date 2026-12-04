# Pack

[![CI/CD](https://github.com/Leony99/Pack/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/Leony99/Pack/actions/workflows/ci-cd.yml)

E-commerce de roupas. O repositório é um monorepo:

| Pasta | O que tem |
|---|---|
| [`backend/`](backend/) | API REST em Spring Boot ([resumo](#backend-pack-api) e [explicação completa](backend/README.md)) |
| [`frontend/`](frontend/) | Loja em TanStack Start (React 19): loja, área do cliente e painel administrativo, com dados de demonstração; o catálogo já pode vir da API ([resumo](#frontend-loja-pack) e [explicação completa](frontend/README.md)) |
| [`.github/`](.github/) | CI/CD no GitHub Actions: o workflow (`workflows/`) e os passos de cada etapa (`actions/`), com testes e publicação automáticos ([explicação](.github/workflows/README.md)) |
| [`google-cloud/`](google-cloud/) | Produção no Google Cloud: os scripts `gcloud` que montaram tudo, a função do disjuntor de custos, os limitadores e o banco no Neon ([explicação](google-cloud/README.md)) |

## Sumário

- [Backend: Pack API](#backend-pack-api)
- [Frontend: loja PACK](#frontend-loja-pack)
- [CI/CD](#cicd)
- [Documentação](#documentação)
- [Próximos passos](#próximos-passos)
- [Autor](#autor)

## Backend: Pack API

A API fica em [`backend/`](backend/), feita com **Spring Boot 4** e **Java 21**, com PostgreSQL 18 (migrações pelo Flyway). Cobre o fluxo completo de uma loja: catálogo com variantes (tamanho e cor), estoque, carrinho, cupons, checkout, pagamento pelo Mercado Pago, frete pelo Melhor Envio, envio e e-mails pelo Resend. Tem login com JWT e controle de acesso por permissão, lida do banco a cada requisição.

Projeto de portfólio, desenvolvido para estudar como uma API de verdade é organizada, protegida, testada e publicada.

**API no ar:** [Swagger da Pack API](https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html). O primeiro acesso pode levar até 1 minuto: a hospedagem é gratuita e a API desliga quando ninguém está usando.

Para rodar (precisa do Docker), de dentro de `backend/`:

```bash
cp .env.example .env          # e preencha os valores
docker compose up --build     # sobe o banco e a API em http://localhost:8080
docker compose stop           # desliga, guardando os dados
./mvnw test                   # 420 testes, com um PostgreSQL descartável (Windows: mvnw.cmd test)
```

Tudo sobre a API (regras de negócio, segurança, organização do código, como rodar, testes, migrações e o Cloud Armor) está em **[`backend/README.md`](backend/README.md)**.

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
npm test           # 62 testes (Vitest)
```

O site é publicado na **Cloudflare Workers** (Worker `pack-loja`), automaticamente a cada envio para a `main` (ver [Publicação](frontend/README.md#publicação-cloudflare)).

Tudo sobre o frontend (páginas, visual, organização, como o código funciona e a publicação) está em **[`frontend/README.md`](frontend/README.md)**.

## CI/CD

A cada envio ao GitHub, o **GitHub Actions** roda os testes da API e do site, monta a imagem Docker e procura falhas de segurança no código (CodeQL) e na imagem (Trivy). Se tudo passa e o envio é para a `main`, ele publica a API nova no Google Cloud Run e o site novo na Cloudflare (CD). Se um teste falha, aquela parte não é publicada.

Como o pipeline funciona, passo a passo, está em **[`.github/workflows/README.md`](.github/workflows/README.md)**.

## Documentação

Fora deste README e do [`AGENTS.md`](AGENTS.md), toda a documentação fica na pasta [`docs/`](docs/), separada por parte. Cada parte (`backend/`, `frontend/`, `google-cloud/`, `.github/workflows/`) tem também o próprio README, que o GitHub mostra ao abrir a pasta.

```
docs/
├── arquitetura.svg          o projeto inteiro numa imagem
├── SEGURANCA.md             ataques barrados, defesas e limites conhecidos
├── FERRAMENTAS.md           ferramentas externas, separadas por parte (hoje, só o gcloud da produção)
├── backend/                 diagramas da API
└── frontend/                diagramas do site
```

Os textos (`.md`) e o `arquitetura.svg` valem para o projeto inteiro e ficam direto em `docs/`. Os diagramas de uma parte ficam na subpasta dela.

- O [`arquitetura.svg`](docs/arquitetura.svg) mostra o projeto inteiro numa imagem, separando o que é código da Pack (site, API e disjuntor) do que é serviço contratado: a nuvem onde cada parte roda (Cloudflare e Google Cloud), os serviços terceirizados (Neon, Mercado Pago, Melhor Envio, Resend) e as ferramentas de desenvolvimento e deploy, com as ligações entre eles.
- O [`SEGURANCA.md`](docs/SEGURANCA.md) junta tudo o que protege a aplicação, do navegador à infraestrutura: cada ataque barrado, a defesa e onde ela está no código, além dos limites conhecidos.
- O [`AGENTS.md`](AGENTS.md) guarda o contexto para uma IA continuar o trabalho: decisões e o porquê de cada uma, armadilhas, estado atual e próximos passos.
- O [`FERRAMENTAS.md`](docs/FERRAMENTAS.md) lista as ferramentas externas de cada parte, para que servem e como usá-las sem deixar nada instalado. Hoje, só a produção precisa de uma: o `gcloud`.

Diagramas do site em [`docs/frontend/`](docs/frontend/), gerados a partir do próprio código (a explicação do site está no [`frontend/README.md`](frontend/README.md)):

- [`estrutura-pastas.svg`](docs/frontend/estrutura-pastas.svg): as pastas e o que fica em cada uma.
- [`rotas.svg`](docs/frontend/rotas.svg): cada página, com a URL, o arquivo, o que mostra e de onde vêm os dados.
- [`fluxo.svg`](docs/frontend/fluxo.svg): o código de uma compra, etapa por etapa, com os erros possíveis.

Diagramas da API em [`docs/backend/`](docs/backend/), gerados a partir do próprio código (a explicação da API está no [`backend/README.md`](backend/README.md)):

- [`erd.svg`](docs/backend/erd.svg): diagrama entidade-relacionamento.
- [`estrutura-pacotes.svg`](docs/backend/estrutura-pacotes.svg) e [`estrutura-pastas.svg`](docs/backend/estrutura-pastas.svg): organização do código.
- [`rotas.svg`](docs/backend/rotas.svg): cada endpoint da API, com quem pode acessar (público, dono ou a permissão do papel) e o que faz.
- [`fluxo.svg`](docs/backend/fluxo.svg): como o código funciona, seguindo uma requisição real (adicionar um item ao carrinho) pelo código de cada etapa: limite por IP, segurança, controller, service, repository e a resposta, com os erros possíveis em cada uma.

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
- [x] E-mails pelo Resend: boas-vindas, recuperação de senha e avisos do pedido (ver [O que a API faz](backend/README.md#o-que-a-api-faz))
- [x] Favicon, imagem de compartilhamento, endereço oficial de cada página, dados da peça para o Google, `robots.txt` e `sitemap.xml` (ver [Buscadores e compartilhamento](frontend/README.md#buscadores-e-compartilhamento))
- [x] Frete real pelo Melhor Envio, com peso e medidas da embalagem de cada produto (ver [O que a API faz](backend/README.md#o-que-a-api-faz)), hoje com o sandbox
- [ ] **Próximo:** Melhor Envio de produção (token da conta real, `MELHOR_ENVIO_URL` e o CEP de origem, etapa `frete` do [setup.sh](google-cloud/gcloud-cli-scripts/setup.sh))
- [ ] **Depois:** etiqueta pelo Melhor Envio: um botão no painel compra a etiqueta e preenche o rastreio do envio
- [ ] **Ao abrir a loja de verdade:** trocar as peças da demonstração pelas reais (com peso, medidas e estoque), revisar os textos e ligar o domínio próprio, também no Resend (ver [Pendências do site](frontend/README.md#pendências))
- [x] **Pagamento pelo Mercado Pago** (Checkout Pro), com aviso assinado, estorno e cancelamento dos pedidos não pagos no prazo (ver [O que a API faz](backend/README.md#o-que-a-api-faz)). Na produção com o token de produção e o webhook (etapa `pagamento` do [setup.sh](google-cloud/gcloud-cli-scripts/setup.sh))
- [x] Migrações do banco com Flyway, no lugar do `ddl-auto=update` (ver [Migrações do banco (Flyway)](backend/README.md#migrações-do-banco-flyway))
- [ ] Cloud Armor na frente da API, para barrar ataques de volume antes do Cloud Run

## Autor

**Leony Costa**
