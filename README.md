# Pack

[![CI/CD](https://github.com/Leony99/Pack/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/Leony99/Pack/actions/workflows/ci-cd.yml)

E-commerce de roupas, feito como projeto de portfólio para estudar como uma aplicação de verdade é organizada, protegida, testada e publicada. Tudo está no ar, com custo zero e deploy automático.

- **Loja:** [pack-loja.pack-frontend.workers.dev](https://pack-loja.pack-frontend.workers.dev)
- **API:** [Swagger da Pack API](https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html)
## As partes

| Pasta | O que é | Stack | Roda em |
|---|---|---|---|
| [`backend/`](backend/README.md) | A API REST: catálogo, estoque, carrinho, checkout, pagamento (Mercado Pago), frete e etiqueta (Melhor Envio), e-mails (Resend), login JWT e acesso por permissão | Java 21, Spring Boot 4, PostgreSQL 18, Flyway | Google Cloud Run + Neon |
| [`frontend/`](frontend/README.md) | A loja: vitrine, compra, área do cliente e painel da equipe, ligados à API pelo servidor do site (BFF) | TanStack Start, React 19, Tailwind 4, GSAP | Cloudflare Workers |
| [`google-cloud/`](google-cloud/README.md) | A produção da API: scripts que montaram tudo, limites e o disjuntor de custos | `gcloud`, Cloud Run functions | Google Cloud |
| [`.github/`](.github/workflows/README.md) | O CI/CD: testes, análise de segurança (CodeQL e Trivy) e publicação automática | GitHub Actions | GitHub |

Cada pasta tem o próprio README, com o detalhe daquela parte.

## Como rodar

Precisa do Docker e do Node.js 22 ou mais novo.

```bash
cd backend
cp .env.example .env          # preencha os valores
docker compose up --build     # banco e API em http://localhost:8080
./mvnw test                   # 420 testes (Windows: mvnw.cmd test)

cd ../frontend
npm install
npm run dev                   # loja em http://localhost:3000, com a API local
npm test                      # 62 testes
```

## CI/CD

A cada envio, o GitHub Actions testa a API e o site, monta a imagem Docker e procura falhas de segurança no código e na imagem. Se tudo passa e o envio é para a `main`, publica a API no Cloud Run e o site na Cloudflare. Detalhes no [README do CI/CD](.github/workflows/README.md).

## Documentação

Fora dos READMEs e do [`AGENTS.md`](AGENTS.md) (contexto para uma IA continuar o trabalho), tudo fica em [`docs/`](docs/):

| Documento | O que mostra |
|---|---|
| [`arquitetura.svg`](docs/arquitetura.svg) | O projeto inteiro numa imagem: o código próprio, onde cada parte roda, os serviços contratados e as ligações |
| [`SEGURANCA.md`](docs/SEGURANCA.md) | Cada ataque barrado, a defesa e onde ela está no código, e os limites conhecidos |
| [`FERRAMENTAS.md`](docs/FERRAMENTAS.md) | As ferramentas externas de cada parte e como usá-las sem instalar |
| [`docs/backend/`](docs/backend/) | Diagramas da API: tabelas (ERD), pacotes, pastas, rotas e o fluxo de uma requisição |
| [`docs/frontend/`](docs/frontend/) | Diagramas do site: pastas, rotas e o fluxo de uma compra |

## Próximos passos

- [x] API com testes, Docker, Swagger e Flyway, em produção no Cloud Run com o Neon
- [x] Site na Cloudflare, ligado à API de ponta a ponta, com SEO e compartilhamento
- [x] CI/CD com análise de segurança e deploy automático
- [x] E-mails (Resend), frete (Melhor Envio) e pagamento (Mercado Pago), todos em produção
- [x] Etiqueta do Melhor Envio pelo painel, com o rastreio seguindo sozinho
- [ ] **Próximo:** Pix no Mercado Pago de produção (a conta ainda não oferece Pix)
- [ ] **Ao abrir a loja de verdade:** peças reais no lugar das de demonstração (hoje com estoque 0, de propósito), textos revisados, domínio próprio, os dados do remetente da etiqueta (CNPJ, telefone e endereço) e testar o fluxo de compra
- [ ] Cloud Armor na frente da API, quando houver uso real (ver [por quê](backend/README.md#por-que-usar-o-cloud-armor))

## Autor

**Leony Costa**
