# Google Cloud: a produção da API

Tudo o que montou e mantém a Pack API em produção no **Google Cloud**:
- **os scripts `gcloud`** que criaram cada recurso (a API no Cloud Run, os segredos, as contas e a ligação com o GitHub);
- **a função do disjuntor de custos**, que roda no próprio Google;
- **como a API roda lá**, com o banco no Neon, e como o custo fica em zero.

Os scripts rodam **no seu computador**, com o `gcloud` (a ferramenta de terminal do Google Cloud) logado na sua conta. Eles não rodam no GitHub: o deploy do dia a dia é feito pelo CD, que só troca a imagem da API. Como usar o `gcloud` sem instalá-lo está no [`FERRAMENTAS.md`](FERRAMENTAS.md).

Os outros assuntos ficam em outros lugares:
- o desenvolvimento local e os testes estão no [README principal](../README.md);
- como uma versão nova chega aqui está no [CI/CD](../.github/workflows/README.md).

**API no ar:** https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html

## Sumário

- [Visão geral](#visão-geral)
- [Do git push até a API no ar](#do-git-push-até-a-api-no-ar)
- [Limitadores](#limitadores)
- [Despertador](#despertador)
- [Fotos dos produtos](#fotos-dos-produtos)
- [Disjuntor de custos](#disjuntor-de-custos)
- [Arquivos desta pasta](#arquivos-desta-pasta)

## Visão geral

```
                        ┌──────────────── GitHub ─────────────────┐
  git push ───────────► │ repositório Leony99/Pack                │
                        │   │                                     │
                        │   ▼  GitHub Actions (.github/workflows) │
                        │  CI: testes + imagem Docker             │
                        │   │ passou e é a main?                  │
                        │   ▼                                     │
                        │  CD: envia a imagem e publica           │
                        └───┬─────────────────────────────────────┘
                            │ token OIDC (sem senha guardada)
┌─────────────────── Google Cloud · São Paulo (southamerica-east1) ──────────────────┐
│                           ▼                                                        │
│  Artifact Registry ──► Cloud Run: pack-api ◄──── Secret Manager                    │
│  (imagens, guarda 2)   (container Spring Boot,    (senha do banco, chave JWT,      │
│                         0 a 1 instância, 1 GB)     senha do admin)                 │
│                           ▲          │                                             │
│                           │          │                                             │
│  Agendador (1 h) + Orçamento ─► Pub/Sub ─► disjuntor ── (85% da cota) ─► tira a    │
│                                          (pack-budget-guard)      API do ar (403)  │
└───────────────────────────┼──────────┼─────────────────────────────────────────────┘
                            │          │ SSL
  usuário / Swagger ─https──┘          ▼
                            Neon · PostgreSQL 18 (AWS São Paulo)
```

| Peça | Onde roda | Função |
|---|---|---|
| **API Spring Boot** | Google **Cloud Run** | A aplicação, em container. O Cloud Run liga o container quando chega uma requisição e o desliga quando fica parado |
| **Banco** | **Neon** | PostgreSQL 18 gerenciado (serverless): o processamento também desliga quando ninguém usa. Fica na mesma região da API |
| **Imagens** | **Artifact Registry** | Guarda as imagens Docker publicadas pelo CD |
| **Segredos** | **Secret Manager** | A senha do banco, a chave do JWT, a senha do admin, a chave do BFF e a chave do Resend (e-mails), entregues à API como variáveis de ambiente |
| **Disjuntor** | **Cloud Scheduler + orçamento + Pub/Sub + Cloud Run functions** | Tira a API do ar antes de a cota grátis acabar |

## Do git push até a API no ar

Você só envia o código. O **CI/CD** (GitHub Actions) testa, monta a imagem Docker, envia ao Artifact Registry e cria uma revisão nova no Cloud Run, tudo sozinho e sem nenhuma senha guardada no GitHub. Esse caminho está explicado em **[`.github/workflows/README.md`](../.github/workflows/README.md)**.

A partir daí, começa a parte de produção:

```
 usuário ──https──► Cloud Run liga o container ──► API (perfil prod) ──SSL──► Neon
                                                       ▲
                                         Secret Manager (senhas e chave JWT)
```

### A API roda

Quando uma requisição chega em `https://pack-api-….run.app`:

1. **O Google recebe pelo HTTPS**, com o certificado e o endereço `.run.app` cuidados por ele.
2. **Se não há container ligado, o Cloud Run liga um** com a imagem da revisão atual (mínimo de 0 instâncias). Essa é a demora do primeiro acesso: o Spring Boot leva alguns segundos para subir.
3. **A API inicia com o perfil `prod`** (`SPRING_PROFILES_ACTIVE=prod`). O [`application-prod.properties`](../backend/src/main/resources/application-prod.properties) se soma à configuração normal:
   - pool de conexões pequeno, para o limite do Neon grátis;
   - logs enxutos;
   - leitura dos cabeçalhos do proxy do Google, para gerar links `https://`. O "Try it out" do Swagger depende disso.

   A porta vem da variável `PORT`, que o Cloud Run informa (`server.port=${PORT:8080}`).
4. **Os segredos chegam como variáveis de ambiente.** O Cloud Run busca no **Secret Manager** a senha do banco, a chave do JWT, a senha do admin, a chave do BFF e a chave do Resend. Eles não estão no código, na imagem nem no GitHub.
5. **A API conecta no Neon** por SSL. O banco também desliga quando fica parado e religa no primeiro acesso, em menos de um segundo.
6. **A resposta volta** ao usuário.
7. **Uns 15 minutos sem requisições, o container desliga** e para de cobrar. A próxima requisição volta ao item 2.

### Vigilância de custo (o tempo todo)

- **De hora em hora,** o disjuntor mede quanto da cota grátis do mês já foi usado e tira a API do ar sozinho se algum recurso passar de **85%**.
- O **orçamento** de R$ 1 é a segunda camada, para qualquer cobrança real.

Os detalhes estão em [Disjuntor de custos](#disjuntor-de-custos).

## Limitadores

A API está hospedada de graça, dentro da cota gratuita do Google Cloud e do Neon. Os limites abaixo mantêm o custo em zero e impedem que um pico de acessos, um robô ou um erro gere uma conta.

**Na API (Cloud Run):**

| Limite | Valor | Por quê |
|---|---|---|
| Instâncias mínimas | **0** | Sem acesso, a API desliga e não cobra nada. O custo é o primeiro acesso mais lento |
| Instâncias máximas | **1** | Teto de custo: mesmo sob muitos acessos, nunca roda mais de uma cópia da API |
| CPU e memória | **1 vCPU e 1 GB** | O suficiente para o Spring Boot. A JVM usa até 75% da memória, para não passar do limite do container |
| CPU só durante requisições | padrão do Cloud Run | A cobrança conta apenas o tempo em que a API está atendendo |
| Requisições simultâneas por instância | **80** | Acima disso, as requisições esperam, em vez de abrir outra instância |
| Tempo máximo por requisição | **60 s** | Uma requisição travada é encerrada, em vez de consumir CPU indefinidamente |

**No banco (Neon):**

| Limite | Valor | Por quê |
|---|---|---|
| Conexões no pool | **até 5**, mínimo 0 | O plano grátis limita as conexões. Com o mínimo 0, as conexões paradas fecham e o Neon pode desligar |

**No Google Cloud em geral:**

| Limite | Valor | Por quê |
|---|---|---|
| Imagens guardadas | **as 2 mais recentes** | Uma regra de limpeza ([`gcloud-scripts/config/limpeza-imagens.json`](gcloud-scripts/config/limpeza-imagens.json)) apaga as antigas, para caber nos 0,5 GB grátis. Vale também para as imagens da função |
| Cota grátis do Cloud Run | **desliga em 85%** | Medida de hora em hora: a API sai do ar antes de qualquer cobrança (ver abaixo) |
| Orçamento | **R$ 1 por mês** | Segunda camada: avisos por e-mail em 50%, 90% e 100% do gasto real, e o disjuntor age em 100% |
| Função do disjuntor | **1 instância, 256 MB, só tráfego interno** | Só o Pub/Sub do próprio Google consegue acioná-la |
| Deploy | **um por vez, só da `main`** | Dois envios seguidos não publicam ao mesmo tempo |
| Permissões | **mínimas por conta** | `pack-api-run` só lê os próprios segredos; `github-deploy` não mexe em permissões; `budget-guard` só mexe no serviço da API |

## Despertador

Sem visitas por uns 15 minutos, o Cloud Run desliga a API (`--min-instances=0`). Quem chega depois espera ela ligar de novo: de 10 a 30 segundos, o tempo de o Spring Boot subir. O despertador evita isso sem custo:

```
 Cloud Scheduler ──a cada 12 min──► GET /actuator/health/liveness ──► a instância continua ligada
 (pack-despertador)                  (não consulta o banco)
```

- **Quantas chamadas:** 5 por hora, cerca de 3.600 por mês, perto de 0,2% dos 2 milhões de requisições grátis. Cada uma dura milissegundos, então o tempo de CPU também fica bem abaixo de 1% da cota.
- **Por que não custa:** na cobrança por requisição, a instância parada entre uma chamada e outra não é cobrada. Já `--min-instances=1` cobraria a instância o mês inteiro, e o disjuntor tiraria a API do ar.
- **Por que essa rota:** a `/actuator/health/liveness` só diz se a aplicação está de pé. A `/actuator/health` completa consulta o banco e acordaria o Neon a cada chamada, gastando a cota de horas dele. Com o Neon dormindo, a primeira consulta depois de um tempo parado espera menos de 1 segundo.
- **Não é garantido:** o Google pode desligar uma instância parada a qualquer momento. Na prática, ela quase sempre fica ligada.
- **Tarefas do Cloud Scheduler:** são duas (`pack-verificar-cota` e `pack-despertador`), dentro das 3 grátis por conta.

## Fotos dos produtos

As fotos que a equipe envia pelo painel ficam no bucket `pack-api-513821-fotos` do Cloud Storage, criado pela etapa `fotos` do [`setup.sh`](gcloud-cli-scripts/setup.sh):

```
 painel ──foto reduzida (WebP, até 1600 px)──► API ──REST do Cloud Storage──► bucket (us-central1)
 site   ◄──────────── https://storage.googleapis.com/pack-api-513821-fotos/<produto>/<foto>.webp
```

- **Não é um servidor:** não liga nem desliga. As fotos ficam sempre disponíveis, e só o uso é cobrado (nunca o tempo parado).
- **Região:** `us-central1`, porque a cota grátis do Cloud Storage só vale nos EUA: 5 GB guardados e 5.000 envios e 50.000 leituras por mês, mais a transferência grátis da América do Norte. Cada foto sai com 150 a 300 KB, e o navegador a guarda por 1 ano (`Cache-Control: immutable`), então a mesma pessoa não gasta leitura de novo. Os valores mudam de tempos em tempos: confira na página de preços do Google.
- **Quem faz o quê:** qualquer pessoa lê (o site mostra as fotos); só a conta da API (`pack-api-run`) grava e apaga, e só neste bucket. A API pega a credencial do servidor de metadados do Cloud Run: nenhuma chave fica guardada.
- **No disjuntor:** quando ele corta, a leitura pública do bucket sai junto com a da API, e o `religar-api.sh` devolve as duas.
- **Para criar:** `bash google-cloud/gcloud-cli-scripts/setup.sh fotos` e, depois, `... setup.sh disjuntor` de novo (a função passa a cuidar também do bucket).

## Disjuntor de custos

O objetivo é **nunca pagar nada**: a API sai do ar antes de a cota grátis do Cloud Run acabar. O orçamento do Google Cloud sozinho não serve para isso. Ele mede dinheiro cobrado, e o uso dentro da cota custa R$ 0, então ele só perceberia depois de a cota acabar. Por isso o disjuntor tem duas camadas, as duas no mesmo tópico do Pub/Sub e na mesma [função](gcloud-scripts/budget-guard/main.py):

```
 1ª camada: cota grátis (principal)
 Cloud Scheduler ──de hora em hora──► Pub/Sub ──► função pack-budget-guard
                                       (budget-alerts)   │ soma o uso do mês no Cloud Monitoring
                                                         │ (tempo de instância e requisições)
                                                         ├─ tudo abaixo de 85% ──► não faz nada
                                                         └─ algum recurso ≥ 85% ─► remove o acesso público da API

 2ª camada: orçamento (qualquer cobrança real)
 Orçamento R$ 1 ──aviso──► Pub/Sub ──► mesma função ── gasto ≥ R$ 1 ──► remove o acesso público da API
```

### Como a cota é medida

A cota grátis mensal do Cloud Run (cobrança por requisição) é de **180 mil vCPU-segundos, 360 mil GiB-segundos e 2 milhões de requisições**. O Google a aplica como um desconto em dinheiro calculado pelo preço das regiões mais baratas (Tier 1). São Paulo é Tier 2, com CPU e memória cerca de 1,4 vez mais caras, então a mesma cota cobre menos segundos aqui:

| Recurso | Cota (preço Tier 1) | Equivale em São Paulo | O disjuntor corta em (85%) |
|---|---|---|---|
| CPU | 180.000 vCPU-s | ~128.600 vCPU-s | ~109.300 vCPU-s (~30 h de API ativa) |
| Memória | 360.000 GiB-s | ~257.100 GiB-s | ~218.600 GiB-s |
| Requisições | 2.000.000 | 2.000.000 | 1.700.000 |

- **O que a função soma:** a cada hora, o tempo de instância cobrável (`billable_instance_time`) e as requisições (`request_count`) de todos os serviços do Cloud Run no mês.
- **Conta conservadora:** o tempo de instância é contado como se tudo tivesse 1 vCPU e 1 GB, o tamanho da API. A própria função, bem menor, entra a mais, o que faz o corte acontecer um pouco antes, nunca depois.
- **Uso típico:** uma verificação normal registra algo como `CPU 0.1%, memória 0.1%, requisições 0.0% (limite 85%)` nos logs da função.
- **A cota vale por conta de faturamento:** se outros projetos do Google Cloud usarem a mesma conta, eles consomem a mesma cota.

### O que acontece no corte

- **A permissão pública sai:** a função remove a permissão que deixa qualquer pessoa (`allUsers`) chamar a API, e a API passa a responder **403**. Requisições barradas pela permissão não são cobradas. A leitura pública do bucket das fotos sai também, e as fotos somem do site.
- **Nada é apagado:** serviço, banco, imagens e configuração continuam lá.
- **Um deploy não religa:** o CD só troca a imagem e não mexe em acessos, então reabrir a API é sempre uma decisão sua.
- **Religar:** rode [`gcloud-cli-scripts/religar-api.sh`](gcloud-cli-scripts/religar-api.sh). Também dá para rodar no Cloud Shell, o terminal do console do Google Cloud, sem instalar nada. Se a cota do mês estiver no limite, a próxima verificação desliga de novo; o normal é religar no mês seguinte, quando a cota se renova.

### Testes feitos

| Camada | Teste | Resultado |
|---|---|---|
| Cota | Verificação normal (limite 85%) | Uso medido (CPU 0,1%), nada feito ✓ |
| Cota | Limite baixado por um instante para 0,01% (o uso de 0,1% passa dele) | API em **403** em ~100 s ✓ |
| Orçamento | Aviso simulado de gasto abaixo do limite | Nada feito ✓ |
| Orçamento | Aviso simulado de gasto acima do limite | API em **403** em ~100 s ✓ |
| — | `religar-api.sh` | API em 200 de novo ✓ |

O limite pode ser trocado pela variável de ambiente `LIMITE` da função, sem mudar o código; foi assim que o teste de corte foi feito.

## Arquivos desta pasta

```
google-cloud/
├── README.md                      este arquivo
├── FERRAMENTAS.md                 o gcloud: para que a produção precisa dele e como usar sem instalar
├── gcloud-cli-scripts/            comandos do gcloud (a CLI) que VOCÊ roda, do seu computador
│   ├── setup.sh                   cria tudo no Google Cloud, em etapas
│   └── religar-api.sh             devolve o acesso público da API depois do disjuntor
└── gcloud-scripts/                o que os scripts ENVIAM ao Google e fica lá
    ├── budget-guard/              código que RODA NO GOOGLE (Cloud Run functions)
    │   ├── main.py                a função disjuntor
    │   └── requirements.txt       dependências da função
    └── config/
        └── limpeza-imagens.json   regra que guarda só as 2 imagens mais recentes
```

| Pasta | O que tem | Quem usa e quando |
|---|---|---|
| `gcloud-cli-scripts/` | Os comandos do `gcloud` | **Você**, no terminal do seu computador. O `setup.sh` uma vez, para montar ou refazer; o `religar-api.sh` só se o disjuntor cortar a API. |
| `gcloud-scripts/config/` | Configurações em arquivo | O `setup.sh` envia ao Google; depois **o Google** as aplica sozinho |
| `gcloud-scripts/budget-guard/` | Código de **Cloud Run functions** | O `setup.sh` (etapa `disjuntor`) envia a pasta da função inteira ao Google, por isso cada função tem a sua pasta. Depois ela roda **no Google**, de hora em hora. |

Nada daqui é lido pelo GitHub nem pela API.

O [`gcloud-cli-scripts/setup.sh`](gcloud-cli-scripts/setup.sh) é o registro de tudo o que existe no Google Cloud e permite refazer a configuração num projeto novo. Ele roda em etapas, nesta ordem:

| Etapa | O que cria |
|---|---|
| `apis` | Ativa os serviços do Google usados |
| `imagens` | Repositório de imagens com a regra de limpeza |
| `segredos` | Segredos no Secret Manager, lidos do `backend/.env.prod` local (fora do git; o modelo é a parte 2 do `backend/.env.example`) |
| `contas` | Contas de serviço da API e do deploy, com permissões mínimas |
| `github` | Workload Identity Federation para o repositório (só a branch `main`) |
| `api` | Primeiro deploy do serviço no Cloud Run, com os limites |
| `disjuntor` | Tópico do Pub/Sub, conta e função do disjuntor (com permissão de ler as métricas de uso) |
| `agendador` | Tarefa do Cloud Scheduler que aciona a medição da cota de hora em hora |
| `despertador` | Tarefa do Cloud Scheduler que chama a API a cada 12 minutos, para ela não desligar (ver [Despertador](#despertador)) |
| `orcamento` | Orçamento de R$ 1 ligado ao tópico (cria ou atualiza) |
| `ipreal` | Segredo `pack-bff-chave` (aleatório), lido pela API como `BFF_CHAVE`: com ele, a API aceita o IP do visitante que o servidor do frontend informa. A hospedagem do site recebe a mesma chave em `PACK_BFF_CHAVE` (copie do console do Secret Manager) |
| `emails` | Segredo `pack-resend-chave`, com a `RESEND_API_KEY` do `backend/.env.prod` (nunca aparece na tela), lido pela API como `RESEND_API_KEY`, e a variável `SITE_URL` (o endereço do site, para os links dos e-mails). Para trocar a chave, atualize o `.env.prod` e rode a etapa de novo. Sem a chave, a API de produção não envia e-mails e o log mostra só o assunto |
| `frete` | Segredo `pack-melhor-envio-token`, com o `MELHOR_ENVIO_TOKEN` do `backend/.env.prod` (nunca aparece na tela), e as variáveis `MELHOR_ENVIO_URL` (sandbox ou produção), `FRETE_CEP_ORIGEM` e `MELHOR_ENVIO_USER_AGENT` no Cloud Run. Sem o token, a API cota o frete por uma tabela por região |
| `pagamento` | Segredos `pack-mercado-pago-token` e `pack-mercado-pago-webhook`, com o `MERCADO_PAGO_TOKEN` e o `MERCADO_PAGO_WEBHOOK_SEGREDO` do `backend/.env.prod` (nunca aparecem na tela), lidos pela API com os mesmos nomes, e a variável `SITE_URL` (para a volta da página de pagamento). No fim, mostra a URL que o webhook do painel do Mercado Pago deve chamar (`<API>/api/v1/pagamentos/mercado-pago`, evento Pagamentos). Sem o token, o pagamento sai aprovado na hora (simulado); sem a chave do webhook, os avisos são recusados |
| `fotos` | Bucket das fotos dos produtos (`us-central1`, leitura pública, gravação só da API) e a variável `IMAGENS_BUCKET` no Cloud Run (ver [Fotos dos produtos](#fotos-dos-produtos)). Depois dela, rode `disjuntor` de novo |

```bash
bash google-cloud/gcloud-cli-scripts/setup.sh <etapa>     # da raiz do repositório, com o gcloud logado
```
