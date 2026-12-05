# Segurança

O que o Pack faz para se proteger: cada ataque, a defesa e onde ela está no código, os limites conhecidos e o que conferir ao mudar algo.

```
 visitante ──https──► Cloudflare (site) ──BFF + chave──► Cloud Run (API) ──SSL──► Neon (banco)
                       CSP com nonce, HSTS,              JWT, permissões, limite por IP,
                       cookie httpOnly                   validação, travas no banco
```

**Princípio:** o site não protege dados. Quem decide tudo (token, dono, permissão, preço, estoque, cupom, frete, pagamento) é a API, em toda requisição. As travas das telas são só experiência de uso.

## Ataques barrados

### No navegador

| Ataque | Defesa | Onde |
|---|---|---|
| **XSS** (injetar script na página) | React escapa todo texto; **CSP com nonce** (só rodam os scripts marcados a cada resposta; estilos e fontes, só do próprio site); token num cookie `httpOnly`, fora do alcance do JavaScript | `frontend/src/lib/csp.ts`, `src/start.ts` |
| **XSS pelos dados da peça** (uma descrição com `</script>`) | O JSON dos dados estruturados entra com o `<` escapado em Unicode, e não fecha a tag | `jsonNaPagina`, em `frontend/src/lib/metadata.ts` |
| **Clickjacking** (a loja num iframe invisível) | `X-Frame-Options: DENY` e `frame-ancestors 'none'` | `frontend/src/server.ts` |
| **CSRF** (outro site agir com o login do cliente) | Cookie `SameSite=Lax`, e as ações são POST; a API não usa cookie | `frontend/src/lib/api/server/` |
| **Rebaixar para HTTP, MIME sniffing, vazar pelo Referer, pedir câmera ou microfone** | HSTS de um ano, cookie `Secure`, `nosniff`, `Referrer-Policy` e `Permissions-Policy` | `frontend/src/server.ts` |
| **Link `javascript:` como imagem** | A API só aceita imagem `https://`; o site só mostra `http(s)` | DTO de imagem, `urlDeImagemSegura` |
| **Redirecionar para uma página falsa de pagamento** | O site só segue para endereços `https` do Mercado Pago | `frontend/src/lib/api/pagina-de-pagamento.ts` |

### Na entrada da API

| Ataque | Defesa | Onde |
|---|---|---|
| **Token falsificado ou adulterado** | Assinatura HS256 conferida em toda requisição; chave de 32+ caracteres no Secret Manager; vence em 60 min | `JwtConfig`, `TokenService` |
| **Escalada de privilégio** | O tipo do token (cliente ou equipe) é conferido; as permissões vêm do banco a cada requisição (tirar vale na hora); ninguém tira de si o acesso à equipe | `TokenAuthenticationConverter`, `SecurityConfig` |
| **IDOR** (trocar o id para ver o pedido de outro) | Regras de "dono": o cliente só acessa o que é dele | `backend/.../auth/` |
| **Força bruta de senha ou de cupom** | 5 erros do mesmo e-mail e IP, ou 20 do mesmo IP, bloqueiam por 15 min; 5 cupons errados, idem; BCrypt deixa cada tentativa cara | `LimiteDeTentativas` |
| **Inundação de um IP** | 120 requisições por minuto por IP (IPv6 por bloco /64), antes da segurança e do banco; 429 com `Retry-After` | `LimitePorIp` |
| **IP forjado** para escapar do limite | Em produção, só vale o IP que o Google acrescenta ao `X-Forwarded-For`; o IP enviado pelo site só vale com a chave do BFF, comparada em tempo constante | `application-prod.properties`, `IpDoVisitante` |
| **Descobrir quem tem conta** pelo "esqueci minha senha" | Resposta sempre igual (202), exista a conta ou não | `RecuperacaoDeSenhaService` |
| **Roubar ou adivinhar o link de nova senha** | Token de 256 bits; o banco guarda só o hash; 30 min e uma vez só; um novo invalida os outros | `RecuperacaoDeSenhaService`, migração V2 |
| **Bombardeio de e-mails** | No máximo 3 links por e-mail a cada 15 min, contando no limite do IP | `LimiteDeTentativas` |
| **Aviso de pagamento falso** | Assinatura HMAC-SHA256 do webhook conferida (sem a chave, tudo é recusado); e a API não confia no aviso: consulta o pagamento no Mercado Pago | `AssinaturaDoMercadoPago`, `PaymentService.sincronizar` |

### Nos dados e nas regras

| Ataque | Defesa | Onde |
|---|---|---|
| **Injeção de SQL** | Consultas parametrizadas (Spring Data JPA); o CodeQL procura caminhos até o SQL | repositories, CI |
| **Upload malicioso** (HTML com nome `.jpg`) | Tipo conferido pelos primeiros bytes; nome gerado pela API; até 5 MB | upload de fotos |
| **HTML injetado no e-mail** | Todo texto passa por `htmlEscape` nos modelos | `ModelosDeEmail` |
| **Valores absurdos** (preço negativo, texto ou senha gigante, página enorme, soma que estoura o `int`) | Tamanho máximo em todo campo; preço entre 0,01 e 1.000.000; senha até 72 bytes (o limite do BCrypt); 99 unidades por item; `Math.addExact`; página com teto | DTOs, carrinho, `Pagina` |
| **Venda dupla** (duas compras da última unidade, ou duplo clique) | `SELECT ... FOR UPDATE` no estoque e no carrinho, numa transação; testado com compras simultâneas | checkout |
| **Preço, frete ou total adulterado** | A API calcula tudo e refaz a cotação do frete; o checkout manda só o id da opção (e o preço visto, para conferir) | checkout, `order/frete/` |
| **Pagar menos, em outra moeda ou aprovar sem pagar** | O pagamento precisa ter o valor exato, em BRL; a equipe só aprova no painel os recebidos por fora (`OUTRO`) | `PaymentService` |
| **Segurar o estoque sem pagar** | Pedido não pago em 30 min (+10) é cancelado, depois de conferir no Mercado Pago | `PrazoDePagamento` |
| **Etiqueta comprada duas vezes** (duplo clique no painel) | O pedido fica travado no banco durante a compra; um envio por pedido | `ShipmentService.gerarEtiqueta` |
| **Estorno duplicado** | Chave de idempotência por pagamento; pedido cancelado não volta | `MercadoPago.estornar` |
| **Pular etapas do pedido ou mexer no estoque sem registro** | O status só avança na ordem; o estoque só muda por movimento, com histórico | `order/`, `InventoryMovementService` |
| **Ler detalhes internos no erro** | Erros num JSON fixo; 5xx viram mensagem genérica, na API e no site | `GlobalExceptionHandler` |

### Na infraestrutura

| Ataque | Defesa | Onde |
|---|---|---|
| **Publicar por outro caminho** (outra branch, fork) | O login do GitHub no Google (OIDC) só aceita o repositório `Leony99/Pack` na `main`; nenhuma senha no GitHub | `google-cloud/gcloud-cli-scripts/setup.sh` |
| **Cadeia de suprimentos** (trocar o código de uma ação ou biblioteca) | Ações fixadas pelo SHA; Trivy reprova CVE crítica ou alta com correção; versões fixas | `.github/` |
| **Conta gigante** (gastar a cota até cobrar) | Disjuntor tira a API do ar em 85% da cota; orçamento de R$ 1; no máximo 1 instância | `google-cloud/` |

## Segredos e dados guardados

- **Segredos de produção** (banco, JWT, admin, chave do BFF, Resend, Melhor Envio, Mercado Pago) ficam no **Secret Manager** e chegam à API como variáveis de ambiente. A chave do BFF do site fica como segredo do Worker na Cloudflare. No computador, só no `backend/.env.prod`, fora do git.
- **CPF:** o do cliente fica só com os números, na conta e copiado no pedido (a etiqueta exige). O cliente vê o próprio; a equipe, com `CUSTOMER_READ` ou `ORDER_MANAGE`. Apagar a conta tira o CPF dela; o do pedido fica, como o endereço. O do remetente (a loja) fica no Secret Manager.
- **Cartão:** nunca passa pela Pack. O cliente paga na página do Mercado Pago; a API guarda só o id do pagamento.
- **E-mails:** o log tem só o assunto. O link de nova senha nunca vai para os logs da produção. O alerta `java/sensitive-log` do CodeQL no `EnvioNoLog` foi dispensado com justificativa: o e-mail inteiro só aparece no log fora da produção, e um teste garante isso.
- **Permissões mínimas:** a API só lê os próprios segredos e grava no bucket de fotos; o deploy não mexe em permissões; o disjuntor só mexe na API. O container roda sem root, e o `Dockerfile` atualiza os pacotes do Alpine.
- **Banco:** SSL até o Neon, que tem restauração a um ponto no tempo. Conta apagada com pedidos tem os dados pessoais anonimizados (LGPD).

## Limites conhecidos

O que **não** está coberto hoje, de propósito ou por custo:

- **Ataque de volume de muitos IPs:** o Cloud Run conta a requisição antes do limite por IP. Barrar na borda exige o [Cloud Armor](../backend/README.md#por-que-usar-o-cloud-armor), que custa todo mês.
- **Token não é revogado ao sair:** vale até vencer (60 min). Para a equipe, as permissões são relidas do banco a cada requisição.
- **Sem verificação em duas etapas.**
- **"Esqueci minha senha" pelo tempo de resposta:** com conta, a API espera o envio do e-mail, e a diferença pode ser medida. O cadastro já revela o mesmo (e-mail repetido dá 409), e os limites freiam tentativas em massa.
- **E-mails sem domínio próprio:** só chegam ao dono da conta do Resend. Antes de vender, é preciso um domínio verificado.
- **CSP com `'unsafe-inline'` nos estilos:** necessário para o React e o GSAP; estilo não executa código.
- **Pagamento real:** a produção usa o token de produção do Mercado Pago. Hoje ninguém compra porque o estoque está em 0.
- **Aviso do Mercado Pago reenviado:** a assinatura não tem prazo, mas reenviar não muda nada, porque a API consulta a situação real.
- **Falhas no meio do pagamento:** um estorno feito com o banco falhando logo depois deixa o pedido como estava (a idempotência impede o segundo estorno); um pagamento cujo aviso nunca chega pode ficar aprovado com o pedido cancelado, visível no painel do Mercado Pago.
- **Link da etiqueta:** é público (quem tiver o link abre o PDF, com nomes e endereços). Só a equipe o pede, e a API não o guarda: cada clique em imprimir gera um novo.
- **Etiqueta paga e não gravada:** se o banco falhar logo depois da compra no Melhor Envio, a etiqueta fica paga sem envio na Pack; os ids ficam no log para achá-la lá.
- **Frete pela tabela de reserva:** com o Melhor Envio fora, a cotação sai da tabela por região, que pode diferir do real. Sem disjuntor: cada cálculo espera até 5 s.

## Como manter

- **Rota nova:** declare a regra no `SecurityConfig` (o padrão é exigir login) e escreva o teste de acesso.
- **Pagamento:** o pedido só muda pelo que a API consulta no Mercado Pago, nunca pelo corpo do aviso. Regra nova entra no `PagamentoPeloMercadoPagoTest`.
- **Endereço externo novo no site** (fonte, imagem, script): inclua no `frontend/src/lib/csp.ts`. Nada de `onclick="..."` nem `<script>` à mão: a CSP bloqueia.
- **Segredo novo:** no Secret Manager (API) ou com `wrangler secret put` (site). Nunca no código nem no git.
- **Ação nova no CI:** sempre pelo SHA, com a versão em comentário.
- **Alerta do CodeQL ou falha do Trivy:** corrigir antes de seguir; dispensar só com justificativa escrita.
- **Mudou uma proteção:** atualize este documento na mesma tarefa.
