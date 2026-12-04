# Google Cloud: a produção da API

Como a Pack API roda em produção no **Google Cloud**, com o banco no **Neon**, sem custo: os scripts que montaram tudo, os limites e o disjuntor que tira a API do ar antes de qualquer cobrança.

**API no ar:** https://pack-api-872578691493.southamerica-east1.run.app/swagger-ui.html

Os scripts rodam no seu computador, com o `gcloud` usado sem instalar (ver [`docs/FERRAMENTAS.md`](../docs/FERRAMENTAS.md)). O deploy do dia a dia não precisa deles: é o [CI/CD](../.github/workflows/README.md) que publica cada versão nova.

## Sumário

- [Visão geral](#visão-geral)
- [Limites](#limites)
- [Despertador](#despertador)
- [Fotos dos produtos](#fotos-dos-produtos)
- [Disjuntor de custos](#disjuntor-de-custos)
- [Arquivos e o setup.sh](#arquivos-e-o-setupsh)

## Visão geral

```
GitHub Actions ──token OIDC, sem senha──► Artifact Registry ──► Cloud Run: pack-api ──SSL──► Neon (PostgreSQL 18)
                                                                  ▲          ▲
                                               Secret Manager ────┘          └──── visitantes / site
                                       Agendador + orçamento ──► disjuntor ──► tira a API do ar (403)
```

| Peça | Onde | Função |
|---|---|---|
| **API** | Cloud Run (São Paulo) | O container do Spring Boot. Liga quando chega uma requisição e desliga depois de ~15 min parado |
| **Banco** | Neon | PostgreSQL 18 serverless, na mesma região; também dorme quando ninguém usa |
| **Imagens** | Artifact Registry | As imagens Docker publicadas pelo CD (guarda as 2 últimas) |
| **Segredos** | Secret Manager | Senha do banco, chave do JWT, admin, chave do BFF e as chaves do Resend, do Melhor Envio e do Mercado Pago e o documento do remetente da etiqueta, entregues como variáveis de ambiente |
| **Fotos** | Cloud Storage | As fotos dos produtos (ver [Fotos dos produtos](#fotos-dos-produtos)) |
| **Disjuntor** | Cloud Scheduler, orçamento, Pub/Sub e Cloud Run functions | Tira a API do ar antes de a cota grátis acabar |

A API sobe com o perfil `prod` ([`application-prod.properties`](../backend/src/main/resources/application-prod.properties)): pool de conexões pequeno para o Neon grátis, logs enxutos e os cabeçalhos do proxy do Google, para os links saírem em `https://`. O [despertador](#despertador) mantém a API ligada; se ela desligar mesmo assim, o primeiro acesso demora de 10 a 30 s, o tempo de o Spring Boot subir.

## Limites

Mantêm o custo em zero mesmo com um pico de acessos, um robô ou um erro.

| Limite | Valor | Por quê |
|---|---|---|
| Instâncias | **0 a 1** | Sem acesso, não cobra; sob muito acesso, nunca roda mais de uma cópia |
| CPU e memória | **1 vCPU e 1 GB**, CPU só durante requisições | O suficiente para o Spring Boot; a cobrança conta só o tempo atendendo |
| Por requisição | **80 simultâneas, 60 s no máximo** | Acima disso, espera; uma requisição travada é encerrada |
| Conexões com o banco | **até 5**, mínimo 0 | O limite do Neon grátis; paradas, as conexões fecham e o Neon dorme |
| Imagens guardadas | **as 2 mais recentes** | Para caber nos 0,5 GB grátis ([regra de limpeza](gcloud-scripts/config/limpeza-imagens.json)) |
| Cota grátis do Cloud Run | **corta em 85%** | Medida de hora em hora pelo disjuntor |
| Orçamento | **R$ 1 por mês** | Segunda camada, para qualquer cobrança real |
| Permissões | **mínimas por conta** | A API só lê os próprios segredos; o deploy não mexe em permissões; o disjuntor só mexe na API |

## Despertador

O Cloud Scheduler (`pack-despertador`) chama `GET /actuator/health/liveness` a cada 12 minutos, para a API não desligar e ninguém esperar ela subir.

- **Não custa:** são ~3.600 chamadas por mês (0,2% da cota de requisições), e a instância parada entre elas não é cobrada. Já manter uma instância sempre ligada cobraria o mês inteiro.
- **Não acorda o banco:** essa rota não consulta o banco. A `/actuator/health` completa acordaria o Neon a cada chamada e gastaria a cota de horas dele.
- **Não é garantido:** o Google pode desligar uma instância parada a qualquer momento.

São duas tarefas no Cloud Scheduler (`pack-verificar-cota` e `pack-despertador`), dentro das 3 grátis.

## Fotos dos produtos

As fotos enviadas pelo painel ficam no bucket `pack-api-513821-fotos`, em `us-central1`: a cota grátis do Cloud Storage só vale nos EUA (5 GB, 5.000 envios e 50.000 leituras por mês). O painel reduz cada foto para WebP de até 1600 px, e o navegador a guarda por 1 ano.

Qualquer pessoa lê; só a conta da API grava e apaga, com a credencial do próprio Cloud Run (nenhuma chave guardada). No corte do disjuntor, a leitura pública do bucket sai junto com a da API.

## Disjuntor de custos

O objetivo é **nunca pagar nada**. O orçamento do Google sozinho não basta: ele mede dinheiro cobrado, e o uso dentro da cota custa R$ 0, então só perceberia depois de a cota acabar. Por isso são duas camadas, na mesma [função](gcloud-scripts/budget-guard/main.py):

```
1ª: cota   Cloud Scheduler ─de hora em hora─► Pub/Sub ─► pack-budget-guard ─ algum recurso ≥ 85% ─► corta
2ª: gasto  Orçamento de R$ 1 ─aviso─────────► Pub/Sub ─► a mesma função ── gasto ≥ R$ 1 ──────► corta
```

**A cota:** 180 mil vCPU-segundos, 360 mil GiB-segundos e 2 milhões de requisições por mês. Ela é um desconto calculado pelo preço das regiões mais baratas; em São Paulo, mais cara, rende cerca de 30% menos (~30 h de API ativa até o corte). A função soma o uso do mês no Cloud Monitoring, contando tudo como se fosse do tamanho da API, para cortar antes, nunca depois.

**No corte:** a função tira o acesso público (`allUsers`) da API e do bucket das fotos, e a API passa a responder **403**, sem cobrança. Nada é apagado, e um deploy não religa. Para religar, rode [`religar-api.sh`](gcloud-cli-scripts/religar-api.sh) (ou cole o comando no Cloud Shell). Com a cota no limite, o normal é religar no mês seguinte.

**Testado:** uso normal (nada feito), limite baixado para 0,01% e aviso falso de gasto (API em 403 em ~100 s nos dois) e o `religar-api.sh` (API em 200 de novo). O limite muda pela variável `LIMITE` da função, sem mudar o código.

## Arquivos e o setup.sh

```
google-cloud/
├── gcloud-cli-scripts/            o que VOCÊ roda, do seu computador
│   ├── setup.sh                   cria tudo no Google Cloud, em etapas
│   └── religar-api.sh             devolve o acesso público depois do disjuntor
└── gcloud-scripts/                o que os scripts ENVIAM ao Google e roda lá
    ├── budget-guard/              a função do disjuntor (Cloud Run functions)
    └── config/limpeza-imagens.json
```

O [`setup.sh`](gcloud-cli-scripts/setup.sh) é o registro de tudo o que existe no Google Cloud e permite refazer a produção num projeto novo. Os segredos vêm do `backend/.env.prod` local (fora do git) e nunca aparecem na tela.

```bash
bash google-cloud/gcloud-cli-scripts/setup.sh <etapa>     # da raiz do repositório, com o gcloud logado
```

| Etapa | O que faz |
|---|---|
| `apis`, `imagens` | Ativa os serviços do Google e cria o repositório de imagens com a limpeza |
| `segredos`, `contas` | Segredos básicos (banco, JWT, admin) e as contas da API e do deploy, com permissões mínimas |
| `github` | Login do GitHub sem senha (Workload Identity Federation), só para a `main` |
| `api` | Primeiro deploy do serviço no Cloud Run, com os limites |
| `disjuntor`, `agendador`, `orcamento` | A função do disjuntor, a medição de hora em hora e o orçamento de R$ 1 |
| `despertador` | A chamada a cada 12 min que mantém a API ligada |
| `fotos` | O bucket das fotos e a variável `IMAGENS_BUCKET` (depois, rode `disjuntor` de novo) |
| `ipreal` | A chave `pack-bff-chave`, com que a API aceita o IP do visitante enviado pelo site |
| `emails` | A chave do Resend e o `SITE_URL` (links dos e-mails) |
| `frete` | O token do Melhor Envio, o endereço dele (sandbox ou produção), o CEP de origem e o remetente da etiqueta (o documento no Secret Manager) |
| `pagamento` | O token e a assinatura do webhook do Mercado Pago; no fim, mostra a URL do webhook |

Para trocar uma chave, atualize o `.env.prod` e rode a etapa de novo. Sem as chaves, a API continua funcionando: frete por tabela, pagamento simulado e e-mail só no log.
