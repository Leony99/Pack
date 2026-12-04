# Ferramentas externas

Ferramentas que o projeto **precisa** para rodar, desenvolver ou atualizar alguma parte, e como usá-las sem deixar nada instalado no computador. Elas estão separadas pela parte do projeto que precisa delas.

| Parte | Ferramentas externas |
|---|---|
| [Google Cloud (produção)](#google-cloud-produção) | `gcloud` |
| Backend (API) | Nenhuma além do Docker e do Java. As dependências ficam no `pom.xml` e o Maven vem junto (`mvnw`) |
| Frontend (site) | Nenhuma além do Node.js. As dependências, inclusive o `wrangler` da Cloudflare, ficam no `package.json` |

Uma ferramenta usada uma vez só, para conferir ou testar algo (ex.: um navegador automatizado para comparar telas), não entra aqui.

## Google Cloud (produção)

### gcloud (Google Cloud CLI)

**O que é:** a ferramenta de linha de comando do Google Cloud. Cria e configura recursos (serviços, permissões, segredos, orçamento) sem precisar clicar no console.

**Para que o projeto precisa dela:**

| Quando | Comando |
|---|---|
| Montar a produção do zero (num projeto novo do Google Cloud) | [`gcloud-cli-scripts/setup.sh`](../google-cloud/gcloud-cli-scripts/setup.sh), etapa por etapa: `apis imagens segredos contas github api disjuntor agendador despertador orcamento` |
| Religar a API depois que o disjuntor de custos a tirou do ar | [`gcloud-cli-scripts/religar-api.sh`](../google-cloud/gcloud-cli-scripts/religar-api.sh) |
| Mudar uma configuração (memória, limites, variáveis, permissões, orçamento) | O comando `gcloud` daquela configuração; depois, atualizar o `setup.sh` para ele continuar sendo o registro de tudo |

O deploy do dia a dia **não** precisa do gcloud no computador: o GitHub Actions publica sozinho a cada envio para a `main` (ver [`.github/workflows/README.md`](../.github/workflows/README.md)).

#### Jeito mais simples: Cloud Shell

O **Cloud Shell** (botão `>_` no topo do console do Google Cloud) já tem o gcloud instalado e logado. Nada vai para o computador. Para comandos curtos, como o do `religar-api.sh`, basta colá-los lá.

#### Rodar os scripts no computador, sem instalar

O `setup.sh` lê o `backend/.env.prod`, que fica só no computador, então ele roda melhor no computador. Para usar o gcloud sem instalá-lo:

1. **Baixar** o `.zip` oficial com Python embutido (`google-cloud-cli-windows-x86_64-bundled-python.zip`, por volta de 100 MB) e descompactar numa pasta temporária, fora do projeto. Não rode o instalador: assim nada entra no PATH do Windows, no registro nem em "Programas instalados".
2. **Isolar a configuração:** apontar a variável `CLOUDSDK_CONFIG` para uma pasta dentro da mesma pasta temporária. O login e as configurações ficam nela, e não em `%APPDATA%\gcloud`.
3. **Entrar:** `gcloud auth login`, com a conta do Google pelo navegador.
4. **Usar:** da raiz do repositório, `bash google-cloud/gcloud-cli-scripts/setup.sh <etapa>` ou `bash google-cloud/gcloud-cli-scripts/religar-api.sh`.
5. **Remover:** `gcloud auth revoke` para revogar o login e, depois, apagar a pasta temporária inteira (programa, configurações e credenciais).

#### Usos até agora

Todos seguiram os passos acima e terminaram com a remoção do passo 5.

| Quando | O que foi feito |
|---|---|
| Montagem da produção | Todas as etapas do `setup.sh`. Testes: um aviso falso de gasto alto tirou a API do ar (403) e o `religar-api.sh` a devolveu (200) |
| Medidor da cota grátis | Etapas `agendador` e `orcamento`, e a função do disjuntor republicada. Testes: medição disparada à mão e corte com o `LIMITE` baixado por um instante |
| Revisão de segurança | O provedor do Workload Identity passou a aceitar só a `main` (`assertion.ref == 'refs/heads/main'`) |
| Publicação do site na Cloudflare | A chave `pack-bff-chave` copiada para o segredo `PACK_BFF_CHAVE` do site, sem passar pela tela (`gcloud secrets versions access ... \| npx wrangler secret put PACK_BFF_CHAVE`, ver [Publicação](../frontend/README.md#publicação-cloudflare)) |
| E-mails pelo Resend | Etapa `emails`: chave no segredo `pack-resend-chave` e `SITE_URL` no Cloud Run (revisão `pack-api-00033`) |
| Frete pelo Melhor Envio (sandbox) | Etapa `frete`: token no segredo `pack-melhor-envio-token`, e `MELHOR_ENVIO_URL`, `FRETE_CEP_ORIGEM` e `MELHOR_ENVIO_USER_AGENT` no Cloud Run (revisão `pack-api-00036`) |
| Pagamento pelo Mercado Pago (produção) | Etapa `pagamento`: token de produção e assinatura do webhook nos segredos `pack-mercado-pago-token` e `pack-mercado-pago-webhook`, e `SITE_URL` no Cloud Run (revisão `pack-api-00039`) |
