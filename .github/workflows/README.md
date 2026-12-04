# CI/CD

Como cada mudança é testada, verificada em segurança e publicada pelo **GitHub Actions**: a API no Google Cloud Run e o site na Cloudflare. Onde a API roda está em [`google-cloud/`](../../google-cloud/README.md); o site, em [`frontend/`](../../frontend/README.md#publicação-cloudflare).

## O caminho de uma mudança

```
git push / pull request ──► .github/workflows/ci-cd.yml
                                  │
   ┌──────────────────────────────┼───────────────────────────────┐
   ▼                              ▼                               ▼
 backend (CI)                   codeql                          frontend (CI)
 testes, imagem Docker, Trivy   análise do código Java          ESLint, tipos, Vitest, build
   │ passou e é push na main?     └─► alertas na aba Security     │ passou e é push na main?
   ▼                                                               ▼
 deploy (CD)                                                    deploy-site (CD)
 imagem ──► Artifact Registry ──► Cloud Run                     wrangler deploy ──► Cloudflare
```

- Cada job roda numa máquina Linux temporária do GitHub.
- Falhou um passo: aquela parte não é publicada, e fica no ar a versão anterior. Os relatórios dos testes ficam para download.
- Pull requests passam pelo CI, mas nunca pelo CD.
- A API e o site andam separados: uma mudança só no site é publicada sem esperar a API, e vice-versa.

## Como está organizado

```
.github/
├── workflows/
│   ├── ci-cd.yml              QUANDO rodar e EM QUE ORDEM
│   └── README.md              este arquivo (aqui, e não em .github/, para não tomar o lugar do README da raiz)
└── actions/                   os PASSOS de cada etapa
    ├── ci-backend/            testes da API, imagem Docker e Trivy
    ├── ci-frontend/           ESLint, tipos, testes e build do site
    ├── codeql/                análise de segurança do código
    ├── deploy/                publicação no Cloud Run
    └── deploy-site/           publicação na Cloudflare
```

O GitHub roda como workflow todo `.yml` de `workflows/`; por isso os passos ficam em `actions/`, chamados com `uses: ./.github/actions/...`.

## CI: integração contínua

A cada envio para a `main` e a cada pull request.

- **API** ([`ci-backend`](../actions/ci-backend/action.yml)): Java 21 com cache do Maven, `./mvnw test` (420 testes, com um PostgreSQL descartável do Testcontainers, sem segredo nenhum), `docker build` para conferir o [`Dockerfile`](../../backend/Dockerfile) e o Trivy na imagem.
- **Site** ([`ci-frontend`](../actions/ci-frontend/action.yml)): Node 24 com cache do npm, `npm ci`, ESLint, TypeScript, Vitest e o build que será publicado.

## Segurança no CI: CodeQL e Trivy

```
                        ┌─ CodeQL ── o nosso código ──────────► falhas no que escrevemos
pull request / push ────┤
                        └─ Trivy ─── a imagem Docker pronta ──► falhas no que usamos de terceiros
```

- **CodeQL** ([`codeql`](../actions/codeql/action.yml)): acompanha a compilação da API e procura caminhos perigosos, como um dado da requisição chegando a uma consulta ou a um log. Usa o conjunto `security-extended`. Os alertas aparecem na aba **Security → Code scanning** e como comentários no PR; não reprovam, mas ficam abertos até serem corrigidos ou dispensados com justificativa.
- **Trivy:** lista cada pacote da imagem (Alpine, o Java e as bibliotecas do `.jar`) e compara com as vulnerabilidades conhecidas (CVEs). Reprova só com uma CVE **crítica ou alta que já tenha correção**. Uma CVE nova pode reprovar um PR que não mexeu em nada: a correção costuma ser atualizar a imagem base ou a dependência.
- **Ações fixadas pelo SHA:** toda ação de fora é referenciada pelo SHA do commit, com a versão num comentário (`uses: aquasecurity/trivy-action@ed142fd... # v0.36.0`). Uma tag pode ser apontada para outro código por quem controla a ação, como aconteceu com o próprio `trivy-action` em março de 2026; o SHA não. Para atualizar, troque o SHA e o comentário, de preferência para uma versão com algumas semanas.

## CD: publicação contínua

Só num envio para a `main` e só depois que o CI daquela parte passou. Um deploy de cada parte por vez (`concurrency`).

**API** ([`deploy`](../actions/deploy/action.yml)):

1. **Entra no Google Cloud sem senha:** o GitHub emite um token OIDC temporário ("repositório `Leony99/Pack`, branch `main`"), e o Google (Workload Identity Federation) só aceita esse repositório nessa branch. Em troca, dá alguns minutos de acesso à conta `github-deploy`.
2. **Monta e envia a imagem** ao Artifact Registry, com o SHA do commit como tag.
3. **Publica uma revisão nova** no Cloud Run. A anterior continua guardada para voltar pelo console.

O deploy só troca a imagem: limites, variáveis, segredos e o acesso público ficam como estão. Por isso ele nunca religa a API depois do [disjuntor de custos](../../google-cloud/README.md#disjuntor-de-custos). A conta de deploy envia imagens e publica revisões, mas não mexe em permissões.

### CD do site (Cloudflare)

O job `deploy-site` monta o build de novo (máquina limpa) e publica com `npx wrangler deploy`, numa versão nova do Worker `pack-loja`. Para voltar: `npx wrangler rollback`. O token só publica Workers, e o segredo `PACK_BFF_CHAVE` fica na Cloudflare, sem passar pelo GitHub.

## Variáveis e segredos do GitHub

Em *Settings → Secrets and variables → Actions*:

| Nome | Tipo | O que é |
|---|---|---|
| `GCP_PROJECT_ID`, `GCP_REGION` | Variável | O projeto do Google Cloud e a região (`southamerica-east1`) |
| `GCP_WIF_PROVIDER`, `GCP_DEPLOY_SA` | Variável | O provedor que aceita o token do GitHub e a conta que o deploy assume |
| `CLOUDFLARE_ACCOUNT_ID` | Variável | A conta da Cloudflare |
| `CLOUDFLARE_API_TOKEN` | Segredo | Token da Cloudflare que só publica Workers |

As variáveis não são secretas: sozinhas, não dão acesso a nada. Nenhuma senha do Google fica no GitHub.
