# Segurança

Tudo o que o Pack faz para se proteger, camada por camada: o ataque, a defesa e onde ela está no código. Os detalhes de cada parte continuam nos READMEs linkados; este documento junta tudo num lugar só.

## Sumário

- [Visão geral](#visão-geral)
- [Ataques barrados](#ataques-barrados)
- [Site (navegador e servidor do frontend)](#site-navegador-e-servidor-do-frontend)
- [API: quem entra](#api-quem-entra)
- [API: o que cada um pode fazer](#api-o-que-cada-um-pode-fazer)
- [API: força bruta e excesso de requisições](#api-força-bruta-e-excesso-de-requisições)
- [API: dados que chegam](#api-dados-que-chegam)
- [API: regras de negócio que não podem ser burladas](#api-regras-de-negócio-que-não-podem-ser-burladas)
- [Dados guardados](#dados-guardados)
- [Infraestrutura e custo](#infraestrutura-e-custo)
- [Código e dependências (CI)](#código-e-dependências-ci)
- [Limites conhecidos](#limites-conhecidos)
- [Como manter](#como-manter)

## Visão geral

```
 visitante ──https──► Cloudflare (site) ──BFF + chave──► Cloud Run (API) ──SSL──► Neon (banco)
              │             │                                │
              │      CSP com nonce, HSTS,           JWT, permissões por papel, limite por IP,
              │      cookie httpOnly, cabeçalhos    limite de tentativas, validação, travas no banco
              │
   o navegador só roda os scripts do site; o token nunca fica ao alcance do JavaScript
```

**Princípio:** o frontend não protege dados. Quem decide tudo (token, dono do recurso, permissão, preço, estoque, cupom, frete) é a API, em toda requisição. As travas das telas são só experiência de uso.

## Ataques barrados

| Ataque | O que o atacante tenta | Defesa | Onde |
|---|---|---|---|
| **XSS** (injeção de script) | Pôr um `<script>` na página para roubar dados ou agir como o cliente | React escapa todo texto; **CSP com nonce** (o navegador só roda scripts marcados); token em cookie `httpOnly`, fora do alcance do JavaScript | `frontend/src/lib/csp.ts`, `src/start.ts`, `src/router.tsx` |
| **XSS pelos dados da peça** | Cadastrar uma descrição com `</script>` para fechar o bloco de dados estruturados (`application/ld+json`) da página de produto e abrir HTML | O JSON entra na página com o `<` trocado por `<` (`jsonNaPagina`): o texto não fecha a tag, e o JSON lido continua igual. A CSP barraria o script de qualquer forma | `frontend/src/lib/metadata.ts`, teste em `metadata.test.ts` |
| **Clickjacking** | Abrir a loja num iframe invisível e fazer o cliente clicar sem ver | `X-Frame-Options: DENY` e `frame-ancestors 'none'` | `frontend/src/server.ts`, `src/lib/csp.ts` |
| **CSRF** | Outro site disparar uma ação com o login do cliente | Cookie `SameSite=Lax` (não vai em POST vindo de outro site), e as funções que alteram dados são POST. A API não usa cookie: cada requisição traz o token | `frontend/src/lib/api/server/`, `SecurityConfig` |
| **Rebaixamento para HTTP** | Interceptar a conexão forçando `http://` | **HSTS** por um ano; cookie `Secure` | `frontend/src/server.ts` |
| **MIME sniffing** | Fazer o navegador tratar um texto como script | `X-Content-Type-Options: nosniff` | `frontend/src/server.ts` |
| **Vazamento pelo Referer** | Ler a URL completa da loja em outro site | `Referrer-Policy: strict-origin-when-cross-origin` | `frontend/src/server.ts` |
| **Abuso de recursos do navegador** | Uma página pedir câmera, microfone ou localização | `Permissions-Policy` desliga os três | `frontend/src/server.ts` |
| **Token falsificado ou adulterado** | Criar um JWT ou mudar o papel dentro dele | Assinatura HS256 conferida em toda requisição; chave de 32+ caracteres no Secret Manager; tokens vencidos recusados (60 min) | `JwtConfig`, `TokenService` |
| **Escalada de privilégio** | Cliente agir como funcionário, ou funcionário manter acesso depois de perder o papel | O tipo do token (`CUSTOMER`/`STAFF`) é conferido; as permissões do funcionário são lidas **do banco a cada requisição** (remover vale na hora); ninguém tira de si o acesso à equipe | `TokenAuthenticationConverter`, `SecurityConfig` |
| **IDOR** (acessar o recurso de outro) | Trocar o id na URL para ver o pedido ou o endereço de outro cliente | Regras de "dono": o cliente só acessa o próprio cadastro, endereços, carrinho e pedidos | `backend/.../auth/` |
| **Força bruta de senha** | Testar milhares de senhas | 5 erros do mesmo e-mail e IP bloqueiam o par por 15 min; 20 falhas do mesmo IP bloqueiam o IP; BCrypt deixa cada tentativa cara | `LimiteDeTentativas` |
| **Descobrir quem tem conta** (enumeração) | Usar o "esqueci minha senha" para saber se um e-mail tem cadastro | A resposta é sempre a mesma (202 e a mesma mensagem na tela), exista a conta ou não | `RecuperacaoDeSenhaService`, `PasswordForm` |
| **Roubo ou adivinhação do link de nova senha** | Adivinhar o token, usar um link antigo ou ler o token no banco | Token de 256 bits aleatórios (`SecureRandom`); o banco guarda só o hash SHA-256; vale 30 minutos e uma vez só; um link novo ou a troca da senha invalida os outros; token inválido conta no limite do IP | `RecuperacaoDeSenhaService`, migração V2 |
| **Bombardeio de e-mails** | Pedir links sem parar para encher a caixa de entrada de alguém (e gastar a cota do Resend) | No máximo 3 links por e-mail a cada 15 minutos; cada pedido conta no limite do IP | `LimiteDeTentativas` |
| **HTML injetado no e-mail** | Cadastrar um nome com `<script>` ou um link falso para aparecer no e-mail | Todo texto do cliente e do banco passa pelo `HtmlUtils.htmlEscape` nos modelos | `ModelosDeEmail` |
| **Força bruta de cupom** | Adivinhar códigos de desconto | 5 códigos errados deixam o cliente 15 min sem usar cupom (a compra sem cupom continua) | `LimiteDeTentativas`, checkout |
| **Inundação de requisições** (DoS de um IP) | Derrubar a API ou gastar a cota grátis | 120 requisições por minuto por IP (IPv6 por bloco /64), antes da segurança e do banco; 429 com `Retry-After` | `LimitePorIp` |
| **IP forjado** | Escrever um IP falso no `X-Forwarded-For` ou no cabeçalho do visitante para escapar do limite | Em produção, o Tomcat lê o `X-Forwarded-For` do Google (modo `native`) e ignora o que o próprio usuário escreve; o cabeçalho do visitante só vale com a chave do BFF, comparada em tempo constante | `application-prod.properties`, `IpDoVisitante` |
| **Deploy por outro caminho** | Usar o acesso do CI ao Google Cloud a partir de outra branch ou de um fork | O Workload Identity Federation só aceita o repositório `Leony99/Pack` **e** a branch `main` | `google-cloud/gcloud-cli-scripts/setup.sh` |
| **Ataque de tempo** (*timing*) | Descobrir a chave do BFF medindo o tempo da resposta | Comparação em tempo constante (`MessageDigest.isEqual`) | `IpDoVisitante` |
| **Injeção de SQL** | Mandar SQL num campo e rodá-lo no banco | Consultas parametrizadas (Spring Data JPA); CodeQL procura caminhos da requisição até o SQL | repositories, CI |
| **Upload malicioso** | Enviar um HTML ou script com nome `.jpg` | O tipo é conferido pelos primeiros bytes (JPEG, PNG, WebP, AVIF); nome novo gerado pela API; até 5 MB | upload de fotos |
| **Estouro de número** | Somar quantidades até o `int` virar negativo e baixar o estoque ao contrário, ou pedir uma página enorme | Teto de 99 unidades por item; checkout recusa quantidade zero ou negativa; movimento de estoque até 100.000; somas com `Math.addExact` (passar do limite dá 422); número da página com teto (`pagina=2147483647` volta vazia em vez de 500) | carrinho, `InventoryMovementService`, `Pagina` |
| **Valores absurdos** | Cadastrar preço negativo (pedido com total negativo) ou desconto de `1e30` | Preço do produto e da variante entre 0,01 e 1.000.000,00, com 2 casas; desconto do cupom com o mesmo teto | DTOs de produto, variante e cupom |
| **Texto ou senha gigante** | Mandar campos enormes para derrubar a API ou estourar o BCrypt | Tamanho máximo em todos os campos de texto (400 com a mensagem do campo, em vez de chegar ao banco); senha de cadastro com até 32 caracteres e 72 bytes, o limite do BCrypt (antes dava 500) | DTOs, Bean Validation |
| **Link `javascript:`** | Cadastrar uma "URL de imagem" que roda código ao ser clicada | A API só aceita URL de imagem `https://`; o site só mostra imagens `http(s)` | DTO de imagem, `urlDeImagemSegura` |
| **Venda dupla** (*race condition*) | Dois clientes comprarem a última unidade ao mesmo tempo, ou um duplo clique criar dois pedidos ou duas linhas no carrinho | `SELECT ... FOR UPDATE` no estoque e no carrinho (um *lock* só na linha do carrinho, para não perder a trava do estoque); o banco não aceita duas linhas da mesma variante no mesmo carrinho; tudo numa transação (rollback se faltar) | checkout, testes de concorrência |
| **Estoque mexido sem registro** | Mudar o estoque editando a variante, só com a permissão de catálogo | O estoque só muda por movimento (com `INVENTORY_MANAGE`), que fica no histórico; o PUT da variante não mexe nele | `InventoryMovementService` |
| **Bloquear a exclusão de uma peça** | Um cliente deixar a variante no carrinho para ninguém conseguir apagá-la | Apagar a variante a tira dos carrinhos; só uma já vendida dá 409 (aí o caminho é desativar) | variantes |
| **Preço adulterado** | Mudar o preço ou o total no navegador | A API calcula preço, frete e total; o pagamento precisa ter o valor exato do pedido; o pedido guarda o preço do momento | checkout, pagamento |
| **Frete adulterado ou cota do Melhor Envio gasta** | Mandar um frete mais barato no checkout, ou chamar a cotação pública em massa | O checkout manda o id da opção (e o preço visto, só para conferir), e a API refaz a cotação com o carrinho dela; preço e embalagem vêm do banco; frete diferente do visto recusa o pedido; até 30 peças por cotação; cotações iguais guardadas por 10 min; limite por IP | `order/frete/`, checkout |
| **Aviso de pagamento falso** | Chamar a rota do webhook dizendo "o pedido X foi pago" | A assinatura do aviso (HMAC-SHA256 com a chave secreta do webhook) é conferida em tempo constante; sem a chave configurada, todo aviso é recusado. E a API não confia no aviso: consulta o pagamento no Mercado Pago com o próprio token e só então muda o pedido | `AssinaturaDoMercadoPago`, `AvisoDoMercadoPagoController`, `PaymentService.sincronizar` |
| **Pagar menos ou em outra moeda** | Pagar um valor menor no Mercado Pago e ter o pedido marcado como pago | O pagamento aprovado precisa ter o valor exato do pedido, em BRL; senão, o pedido não muda e o erro vai para o log | `PaymentService.sincronizar` |
| **Aprovar sem pagar** | Um funcionário (ou um token roubado de funcionário) aprovar no painel um pagamento que não entrou | Com o Mercado Pago, o PATCH do pagamento só vale para os recebidos por fora (`OUTRO`); os outros mudam só pelo Mercado Pago | `PaymentService.updateStatus` |
| **Redirecionamento para golpe** | Fazer o site mandar o cliente para uma página falsa de pagamento | O site só segue para endereços `https` do domínio do Mercado Pago | `frontend/src/lib/api/pagina-de-pagamento.ts` |
| **Segurar o estoque sem pagar** | Fazer pedidos e não pagar, para esgotar as peças | O pedido não pago em 30 min (mais 10 de folga) é cancelado, e as peças voltam; antes, a API confere no Mercado Pago se foi pago | `PrazoDePagamento` |
| **Estorno duplicado** | Cancelar duas vezes para receber o dinheiro duas vezes | O estorno vai com uma chave de idempotência por pagamento; o pedido cancelado não volta | `MercadoPago.estornar`, `OrderStatus` |
| **Pular etapas do pedido** | Marcar como pago ou enviado sem pagar, ou voltar um pagamento aprovado para pendente | O status só avança na ordem; o PATCH do pedido só aceita CANCELADO (pago vem do pagamento aprovado, enviado vem do envio); RECUSADO e ESTORNADO são finais; envio só depois do pagamento | `order/` |
| **Vazamento de detalhes internos** | Ler a pilha do erro para mapear o sistema | Erros 4xx num formato fixo; 5xx viram mensagem genérica, no site e na API | `GlobalExceptionHandler`, `frontend/src/lib/api/` |
| **Ataque à cadeia de suprimentos** | Trocar o código de uma ação do GitHub ou de uma biblioteca | Ações fixadas pelo SHA; Trivy reprova CVE crítica ou alta com correção; versões fixas | `.github/` |
| **Conta gigante** (ataque de custo) | Gastar a cota até gerar cobrança | Disjuntor tira a API do ar em 85% da cota; orçamento de R$ 1; teto de 1 instância | `google-cloud/` |

## Site (navegador e servidor do frontend)

Detalhes em [frontend/README.md#segurança](../frontend/README.md#segurança).

- **Token fora do navegador:** o JWT fica num cookie com estas proteções:
  - `httpOnly`: o JavaScript da página não consegue ler;
  - `Secure`: só vai por HTTPS;
  - `SameSite=Lax`: não vai em POST vindo de outro site;
  - nunca no `localStorage`.
- **BFF (o servidor do site chama a API):**
  - o endereço da API (`PACK_API_URL`) e o nome do cookie ficam só no servidor. Foi conferido no build que não aparecem nos arquivos da página;
  - as funções de servidor validam o que o navegador manda (id em formato UUID, busca curta) e só chamam caminhos que começam em `/api/v1/`.
- **CSP com nonce** em todas as páginas:
  - um código aleatório novo a cada resposta marca os scripts legítimos, e o navegador só roda esses;
  - a lista também restringe estilos, fontes, imagens (o site e o bucket de fotos), conexões (só o próprio site), plugins, `<base>` e formulários.
- **Cabeçalhos em todas as respostas:** `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy` e HSTS (por HTTPS).
- **Imagens:** só URLs `http(s)` vindas da API viram imagem (nada de `javascript:`).
- **Segredo na Cloudflare:** a chave do BFF (`PACK_BFF_CHAVE`) fica como segredo do Worker (`wrangler secret put`), fora do código e do `wrangler.jsonc`.

## API: quem entra

Detalhes em [README.md#segurança](../backend/README.md#segurança).

- **Login com JWT:**
  - assinado com HS256;
  - vale 60 minutos;
  - conferido pelo OAuth2 Resource Server do Spring em toda requisição.
- **Sem sessão:** a API é *stateless* (`SessionCreationPolicy.STATELESS`), e o token vai no cabeçalho `Authorization`. Por isso o CSRF não se aplica a ela.
- **Senhas em BCrypt,** nunca em texto. Todo cliente tem senha (`senha_hash` é obrigatória no banco): não existe conta que entre sem senha.
- **Esqueci minha senha (só clientes):**
  - o pedido responde sempre 202, exista a conta ou não;
  - o link leva um token de 256 bits, e o banco guarda só o hash SHA-256 (quem ler o banco não consegue usar o link);
  - vale 30 minutos e uma vez só; um link novo invalida os anteriores, e usar um apaga os outros;
  - a nova senha segue as regras do cadastro (8 a 32 caracteres, até 72 bytes);
  - as telas `/login/recuperar` e `/login/redefinir` ficam fora do Google (`noindex`), e a `Referrer-Policy` impede que o token na URL vá para outro site.
- **Senha de cadastro com até 32 caracteres e 72 bytes:** o BCrypt ignora o que passa de 72 bytes. Antes, uma senha longa dava 500; agora dá 400 com a mensagem do campo. O login não tem esse limite.
- **Fechado por padrão:** toda rota que não foi liberada exige login (`anyRequest().authenticated()`). Públicos são só:
  - o catálogo (leitura);
  - cadastro e login;
  - o *health check*;
  - o Swagger, que fica no ar de propósito, como vitrine.

## API: o que cada um pode fazer

- **Cliente:** só o que é dele (cadastro, endereços, carrinho, pedidos). As regras de "dono" ficam em `auth/`.
- **Funcionário:** pelas permissões do papel:

  | Papel | Permissões |
  |---|---|
  | ADMIN | todas |
  | ESTOQUISTA | catálogo e estoque |
  | ATENDENTE | pedidos e consulta de clientes |
  | SUPERVISOR | estoquista + atendente |

- **Permissões lidas do banco a cada requisição:** excluir um funcionário, trocar o papel dele ou tirar uma permissão vale na hora, mesmo com um token já emitido.
- **Todas as regras de acesso num lugar só:** [`SecurityConfig`](../backend/src/main/java/com/leonycosta/packapi/config/SecurityConfig.java).

## API: força bruta e excesso de requisições

- **Link de nova senha:** no máximo 3 por e-mail a cada 15 minutos, e cada pedido conta no limite do IP. Um token inválido também conta no limite do IP.
- **Login e cadastro:**
  - 5 senhas erradas do mesmo e-mail e IP bloqueiam esse par por 15 min;
  - 20 falhas do mesmo IP bloqueiam o IP por 15 min.
- **Cupons:** 5 códigos errados no checkout bloqueiam o uso de cupom por 15 min.
- **Limite geral:** 120 requisições por minuto por IP, em todas as rotas. Para IPv6, conta o bloco /64 inteiro.
  - O filtro [`LimitePorIp`](../backend/src/main/java/com/leonycosta/packapi/config/LimitePorIp.java) roda antes da segurança e dos controllers: uma requisição recusada não confere token nem consulta o banco.
- **Bloqueado = 429** com `Retry-After`, sem conferir senha ou cupom. Isso também protege a cota grátis de CPU, porque o BCrypt é caro de propósito.
- **IP real pelo site:** o servidor do site manda o IP de cada visitante com a chave combinada (`BFF_CHAVE`).
  - O [`IpDoVisitante`](../backend/src/main/java/com/leonycosta/packapi/config/IpDoVisitante.java) só aceita esse IP quando a chave confere, comparada em tempo constante.
  - Sem a chave, o cabeçalho é ignorado.

## API: dados que chegam

- **Validação:** todo corpo de requisição passa pelo Bean Validation (`@Valid`). Campos obrigatórios, tamanhos e faixas são conferidos antes do service.
  - Todo campo de texto tem tamanho máximo. Antes, um texto grande chegava ao banco e virava um 409 enganoso; agora é 400.
  - Preços entre 0,01 e 1.000.000,00, com 2 casas; o desconto do cupom tem o mesmo teto.
  - URL de imagem só `https://`. Antes, `javascript:...` era aceito e rodaria código no navegador de quem clicasse.
- **Regras no próprio banco:** cada coluna de enum tem uma regra `CHECK` com os valores permitidos, criada pelas migrações do Flyway. Um teste compara as regras com os enums do Java.
- **Busca:** exige pelo menos 3 letras (com menos, 400) e usa um índice, para não ler a tabela inteira a cada busca.
- **Paginação com teto:** no máximo 100 itens por página, em todas as listagens.
- **Fotos:**
  - o tipo é conferido pelos primeiros bytes do arquivo, e não pela extensão;
  - até 5 MB;
  - nome novo gerado pela API;
  - guardadas no Cloud Storage com a identidade do Cloud Run, sem chave guardada.
- **Erros padronizados:** 400, 401, 403, 404, 409, 422 e 429 sempre no mesmo JSON, sem pilha nem detalhes internos.

## API: regras de negócio que não podem ser burladas

- **Preço e total:** calculados pela API. O pedido guarda o preço, o endereço e o SKU do momento da compra.
- **Pagamento:** precisa ter o valor exato do pedido e segue PENDENTE → APROVADO → ESTORNADO (ou → RECUSADO), sem voltar atrás. Com o Mercado Pago, quem diz que foi aprovado é ele, consultado pela API; um pagamento que chega com o pedido já cancelado é devolvido.
- **Status do pedido:** só avança na ordem. Pago só por pagamento aprovado; envio só depois do pagamento.
- **Estoque:**
  - só muda por movimento registrado (entrada, saída ou ajuste);
  - travado no banco (`FOR UPDATE`) durante o checkout;
  - testado com compras simultâneas.
- **Carrinho:** travado enquanto muda ou vira pedido. No máximo 99 unidades por item: sem o teto, uma soma enorme virava número negativo.
- **Cancelamento:** devolve o estoque e estorna o pagamento. Pago pelo Mercado Pago, o dinheiro é devolvido por ele antes de tudo: se o estorno falhar, o pedido não é cancelado.

## Dados guardados

- **E-mails:**
  - a chave do Resend fica no Secret Manager (`pack-resend-chave`);
  - o e-mail só sai depois de o banco gravar, e uma falha no envio não desfaz o pedido;
  - o log do envio tem só o assunto, sem o endereço do cliente;
  - sem a chave, na produção, nada é enviado e o log mostra só o assunto: o link de nova senha nunca vai para os logs do Google Cloud. Só no desenvolvimento o e-mail inteiro aparece no log, para dar para testar.
    - O CodeQL aponta essa linha (`java/sensitive-log`, em `EnvioNoLog`). O alerta foi dispensado com justificativa: ela só roda fora do perfil `prod`, e o `EnvioNoLogTest` garante que, sem o conteúdo, nada vai para o log.
- **Pagamento:** os dados do cartão nunca passam pela Pack: o cliente paga na página do Mercado Pago. O token e a chave do webhook ficam no Secret Manager (`pack-mercado-pago-token` e `pack-mercado-pago-webhook`, etapa `pagamento` do `setup.sh`); o token só sai da API para o Mercado Pago. A API manda ao Mercado Pago o e-mail do cliente e o total do pedido; guarda só o id do pagamento lá (`gateway_id`).
- **Frete:** o token do Melhor Envio fica no Secret Manager (`pack-melhor-envio-token`, etapa `frete` do `setup.sh`) e só sai da API para o Melhor Envio. O log da cotação não guarda o CEP inteiro.
- **Segredos de produção** (senha do banco, chave do JWT, senha do admin, chave do BFF): no **Secret Manager** do Google Cloud, entregues à API como variáveis de ambiente.
  - Na Cloudflare, o segredo fica no Worker.
  - No computador, no `backend/.env.prod`, que está no `.gitignore`.
- **Banco:** conexão com SSL até o Neon. O Neon tem restauração a um ponto no tempo, que serve de backup.
- **Conta apagada (LGPD):** sem pedidos, o cadastro é apagado. Com pedidos, os dados pessoais são anonimizados e os pedidos ficam como histórico.
- **Newsletter:** sair da lista desativa a inscrição. A lista exige a permissão `STAFF_MANAGE`.

## Infraestrutura e custo

Detalhes em [google-cloud/README.md](../google-cloud/README.md).

- **Deploy sem senha guardada:** o GitHub Actions entra no Google Cloud por **OIDC** (Workload Identity Federation), com um token temporário, sem chave de conta de serviço.
  - A condição exige o repositório `Leony99/Pack` **e** a branch `main`: um PR, outra branch ou um fork não conseguem publicar.
- **IP real atrás do Google:** em produção, o Tomcat lê o `X-Forwarded-For` no modo `native`, que pega o IP que o Google acrescentou e ignora o que o próprio usuário escreveu no cabeçalho. Sem isso, os limites por IP seriam burlados trocando o cabeçalho.
- **Permissões mínimas por conta:**
  - `pack-api-run` só lê os próprios segredos e grava no bucket de fotos;
  - `github-deploy` não mexe em permissões;
  - `budget-guard` só mexe no serviço da API.
- **Container sem root:** a imagem roda com o usuário `pack` (`backend/Dockerfile`).
- **Pacotes do sistema atualizados:** o `Dockerfile` roda `apk upgrade` ao montar a imagem. Assim, uma correção do Alpine que sai antes de a imagem base ser republicada já entra no deploy (foi o caso do OpenSSL, CVE-2026-124709, em 2026-12-01).
- **Tetos do Cloud Run:**
  - 1 instância no máximo;
  - 1 vCPU e 1 GB;
  - 60 s por requisição;
  - 80 requisições simultâneas.
- **Disjuntor de custos:**
  - de hora em hora, mede a cota grátis e tira a API do ar (403) em 85%;
  - o orçamento de R$ 1 é a segunda camada;
  - a função só aceita tráfego interno (Pub/Sub);
  - nada é apagado no corte.
- **Deploy:** um por vez, só da `main`, e só depois dos testes.

## Código e dependências (CI)

Detalhes em [.github/workflows/README.md](../.github/workflows/README.md#segurança-no-ci-codeql-e-trivy).

- **CodeQL** (`security-extended`), a cada PR e push. Procura caminhos perigosos no código: dado da requisição chegando ao SQL ou ao log, comparação de segredo vulnerável a tempo, segurança desligada.
- **Trivy** na imagem Docker: reprova o CI com CVE crítica ou alta que já tenha correção, no Alpine, no Java e nas bibliotecas.
- **Ações do GitHub fixadas pelo SHA,** e não pela tag. A tag pode ser trocada por quem controla a ação, como no ataque ao `trivy-action` em março de 2026.
- **Versões fixas:** `package-lock.json`, Maven Wrapper e o wrangler fixo no `package.json`.
- **Testes de segurança:**
  - tokens adulterados e vencidos;
  - as permissões de cada papel;
  - as rotas públicas;
  - a CSP (`csp.test.ts`);
  - concorrência no estoque.

## Limites conhecidos

O que **não** está coberto hoje, de propósito ou por custo:

- **Ataque de volume vindo de muitos IPs:** o Cloud Run conta a requisição antes de ela chegar ao limite por IP. Barrar na borda exige o **Cloud Armor** (cerca de US$ 18 por mês). O plano está em [README.md#por-que-usar-o-cloud-armor](../backend/README.md#por-que-usar-o-cloud-armor).
- **Token não é revogado ao sair:** a API não guarda sessões, então o token vale até expirar (60 min). Para funcionários, as permissões são relidas do banco, o que corta o acesso na hora.
- **Sem verificação em duas etapas.**
- **Tempo de resposta do "esqueci minha senha":** quando o e-mail tem conta, a API espera o envio pelo Resend, então a resposta demora um pouco mais. Medindo o tempo, dá para suspeitar se um e-mail tem conta. É o mesmo que o cadastro já revela (e-mail repetido dá 409), e o limite de 3 pedidos por e-mail e o do IP freiam quem tentar em massa.
- **E-mails sem domínio próprio:** o remetente de testes do Resend só entrega para o e-mail da conta do Resend. Antes de vender, é preciso um domínio verificado (com SPF e DKIM, que o Resend configura), senão os clientes não recebem.
- **Token de nova senha na URL:** fica no histórico do navegador de quem abriu o link. Ele vale 30 minutos e uma vez só, o que limita o risco.
- **Estilos com `'unsafe-inline'` na CSP:** necessário para o React e o GSAP. Estilo não executa código.
- **Pagamento real na produção:** a produção usa o token de produção do Mercado Pago, então um pagamento lá é dinheiro de verdade. Hoje ninguém compra porque o estoque está em 0. Sem o token (desenvolvimento, testes), o pagamento sai aprovado na hora (simulado).
- **Aviso do Mercado Pago repetido de propósito:** a assinatura não tem prazo de validade, então um aviso capturado pode ser reenviado. Não muda nada: a API consulta a situação real no Mercado Pago, e o mesmo aviso de novo não altera o pedido.
- **Estorno feito e banco que falha:** se o Mercado Pago devolver o dinheiro e o banco falhar logo depois, o pedido continua como estava (com o dinheiro devolvido). A chave de idempotência impede um segundo estorno quando alguém cancelar de novo.
- **Pagamento que chega depois do prazo:** se o aviso e a conferência falharem, o pedido pode ser cancelado com um pagamento aprovado no Mercado Pago. Quando o aviso chegar, o dinheiro é devolvido; se nunca chegar, o dono vê o pagamento no painel do Mercado Pago.
- **Frete pela tabela de reserva:** se o Melhor Envio não responder (fora do ar ou token vencido), a cotação sai da tabela por região, que pode cobrar menos ou mais que o real. O motivo fica no log da API. Essa cotação não é guardada, e o checkout recusa o pedido se o preço mudar entre o cálculo e a conclusão. Não há disjuntor: com o Melhor Envio lento, cada cálculo espera até 5 s antes de cair na tabela.
- **Fotos públicas:** qualquer pessoa com a URL vê a foto, o que é esperado para uma loja.

## Como manter

- **Rota nova:** declare a regra no `SecurityConfig`, porque o padrão é exigir login, e escreva o teste de acesso.
- **Mudar o pagamento:** o pedido só muda pelo que a API consulta no Mercado Pago (`PaymentService.sincronizar`), nunca pelo corpo do aviso. Uma regra nova de pagamento entra no `PagamentoPeloMercadoPagoTest`.
- **Endereço de fora novo no site** (fonte, imagem, script de terceiros): inclua-o na lista do `frontend/src/lib/csp.ts`, senão o navegador bloqueia.
- **Nada de `onclick="..."` nem `<script>` escrito à mão no HTML:** a CSP bloqueia.
- **Segredo novo:** vai para o Secret Manager (API) ou para `wrangler secret put` (site). Nunca para o código, o `wrangler.jsonc` ou o git.
- **Ação nova no CI:** sempre pelo SHA, com a versão em comentário.
- **Alerta do CodeQL ou falha do Trivy:** corrigir antes de seguir. Dispensar só com uma justificativa escrita.
- **Mudou alguma proteção:** atualize este documento na mesma tarefa.
