# Ferramentas externas

Ferramentas que o projeto precisa para rodar, desenvolver ou atualizar uma parte, e como usá-las sem deixar nada instalado.

| Parte | Ferramentas externas |
|---|---|
| [Google Cloud (produção)](#google-cloud-produção) | `gcloud` |
| Backend (API) | Nenhuma além do Docker e do Java (o Maven vem no `mvnw`) |
| Frontend (site) | Nenhuma além do Node.js (o `wrangler` da Cloudflare está no `package.json`) |

Uma ferramenta usada uma vez só, para conferir algo, não entra aqui.

## Google Cloud (produção)

### gcloud

A ferramenta de linha de comando do Google Cloud. O projeto precisa dela para:

- montar a produção do zero: [`setup.sh`](../google-cloud/gcloud-cli-scripts/setup.sh), etapa por etapa;
- religar a API depois do disjuntor de custos: [`religar-api.sh`](../google-cloud/gcloud-cli-scripts/religar-api.sh);
- mudar uma configuração (limites, variáveis, segredos). Depois, atualize o `setup.sh`, que é o registro de tudo.

O deploy do dia a dia não precisa dela: o [CI/CD](../.github/workflows/README.md) publica sozinho.

**Comando curto:** cole no **Cloud Shell** (botão `>_` no console do Google Cloud), que já tem o `gcloud` logado.

**Os scripts, no computador e sem instalar** (eles leem o `backend/.env.prod`, que só existe ali):

1. Baixe o `.zip` oficial com Python embutido (`google-cloud-cli-windows-x86_64-bundled-python.zip`, ~100 MB) e descompacte numa pasta temporária, fora do projeto. Não rode o instalador.
2. Aponte `CLOUDSDK_CONFIG` para uma pasta dentro da mesma pasta temporária, para o login não ir para `%APPDATA%`.
3. `gcloud auth login`, pelo navegador.
4. Da raiz do repositório: `bash google-cloud/gcloud-cli-scripts/setup.sh <etapa>`.
5. No fim: `gcloud auth revoke` e apague a pasta temporária inteira.

**Usos até agora** (todos terminaram com o passo 5):

| Quando | O que foi feito |
|---|---|
| Montagem da produção | Todas as etapas; o disjuntor foi testado (403) e religado (200) |
| Medidor da cota grátis | Etapas `agendador` e `orcamento` e a função do disjuntor republicada |
| Revisão de segurança | O login do GitHub passou a aceitar só a `main` |
| Site na Cloudflare | A chave `pack-bff-chave` copiada para o segredo do site, sem passar pela tela |
| E-mails pelo Resend | Etapa `emails` (revisão `pack-api-00033`) |
| Frete pelo Melhor Envio (sandbox) | Etapa `frete` (revisão `pack-api-00036`) |
| Pagamento pelo Mercado Pago (produção) | Etapa `pagamento` (revisão `pack-api-00039`) |
| Melhor Envio de produção | Etapa `frete` (revisões `pack-api-00045` e `pack-api-00046`) |
