# Frontend: loja PACK

A loja da Pack em **TanStack Start** (React 19 com renderização no servidor): vitrine, compra, área do cliente e painel da equipe, todos ligados à [Pack API](../backend/README.md).

**No ar:** [pack-loja.pack-frontend.workers.dev](https://pack-loja.pack-frontend.workers.dev), na Cloudflare Workers.

## Sumário

- [O que tem](#o-que-tem)
- [Stack](#stack)
- [Como rodar](#como-rodar)
- [Como funciona](#como-funciona)
- [Visual](#visual)
- [Publicação (Cloudflare)](#publicação-cloudflare)
- [Buscadores e compartilhamento](#buscadores-e-compartilhamento)
- [Segurança](#segurança)
- [Testes e qualidade](#testes-e-qualidade)
- [Pendências](#pendências)
- [Documentação](#documentação)

## O que tem

| Área                 | Páginas                                                                                                                                     |
| -------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| **Loja**             | Home, catálogo com filtros, coleções (drops), produto (galeria, tamanhos, cores, frete) e busca                                             |
| **Compra**           | Carrinho, cupom, checkout (endereço, entrega, pagamento no Mercado Pago) e acompanhamento do pagamento                                      |
| **Conta do cliente** | Login, cadastro, recuperação de senha, pedidos (acompanhar, pagar, cancelar), endereços e dados                                             |
| **Painel da equipe** | Visão geral, produtos, coleções, tags, estoque, pedidos (com a etiqueta do Melhor Envio), cupons, clientes, colaboradores, atendimento e newsletter, cada aba pela permissão |
| **Conteúdo**         | Contato, FAQ, tabela de medidas, políticas, newsletter e 404                                                                                |

## Stack

|           |                                                                      |
| --------- | -------------------------------------------------------------------- |
| Framework | TanStack Start 1 (React 19, Vite 8, renderização no servidor)        |
| Rotas     | TanStack Router, uma rota por arquivo em `src/routes`                |
| Dados     | TanStack Query: carregados no `loader` da rota e enviados com o HTML |
| Visual    | Tailwind CSS 4, shadcn/ui e ícones Lucide                            |
| Fontes    | Anton e Inter pelo `@fontsource`, servidas pelo próprio site         |
| Animação  | GSAP com ScrollTrigger e SplitText                                   |
| Qualidade | TypeScript estrito, ESLint, Prettier e Vitest                        |

## Como rodar

Precisa do Node.js 22 ou mais novo.

```bash
npm install
npm run dev        # http://localhost:3000, com a API local (suba antes, em backend/: docker compose up -d)
npm run dev:demo   # o mesmo, só com dados de demonstração (sem API)
npm run build      # build de produção, com a API do Cloud Run
```

Cada modo tem o seu `.env` (`.env.development`, `.env.demo`, `.env.production`), que só guarda o endereço da API e vai para o git. Para mudar algo só na sua máquina, crie um `.env.development.local` a partir do `.env.example`.

| Variável         | Onde vale            | O que faz                                                            |
| ---------------- | -------------------- | -------------------------------------------------------------------- |
| `VITE_USAR_API`  | Navegador e servidor | `true` usa a API; `false`, a demonstração                            |
| `PACK_API_URL`   | Só no servidor       | Endereço da API. Sem `VITE_`, nunca chega à página                   |
| `PACK_BFF_CHAVE` | Só no servidor       | Chave do IP do visitante (ver abaixo). Na produção, só na Cloudflare |

## Como funciona

```
tela ──► src/lib/api ──┬─ demonstração: src/data, na memória
                       └─ modo API: função de servidor ──► servidor do site ──► Pack API
```

- **BFF:** o navegador nunca chama a API. Ele chama uma função de servidor do TanStack Start, e o servidor do site chama a API (`src/lib/api/server/http.ts`). O endereço da API e o token ficam só no servidor; o token vai num cookie `httpOnly`.
- **Dados pela rota:** o `loader` busca antes de a página aparecer, e o cache do TanStack Query vai junto com o HTML. Telas e componentes só buscam dados por `@/lib/api`.
- **IP do visitante:** como todos chegariam à API com o IP do servidor, o site manda o IP real (`X-Pack-Ip-Visitante`, do `CF-Connecting-IP`) com a chave `PACK_BFF_CHAVE`. A API só aceita o IP quando a chave confere, e os limites por IP valem por pessoa.
- **Catálogo pelas tags:** cada tag da API tem um filtro (estilo, categoria ou coleção), escolhido no painel, e a própria tag vira a opção do filtro. Uma coleção é uma tag de coleção, e o drop da home é o da peça mais nova. Destaques são os mais vendidos; o selo NOVO, peças com até 3 meses.
- **Pagamento:** o checkout leva ao Mercado Pago (só a endereços `https` dele). Na volta, a página do pedido confere o pagamento e acompanha até o aviso chegar; enquanto o pedido aguarda, mostra o prazo e os botões para pagar de novo.
- **Erros:** numa ação, a mensagem aparece na tela; recurso que não existe dá 404; falha ao carregar mostra "Tentar novamente". Com a API fora do ar, a home abre sem as linhas de produtos.

O caminho completo de uma compra, com o código de cada etapa, está no [`fluxo.svg`](../docs/frontend/fluxo.svg).

**Convenções:** o nome do arquivo de rota vira a URL (`suporte.faq.tsx` → `/suporte/faq`, `$id` é parâmetro, `_` no fim não entra na URL). O `routeTree.gen.ts` é gerado: não edite. Valores fixos ficam em `src/lib/dominio.ts`. Comentários e textos em português.

## Visual

Preto e branco, Anton nos títulos e Inter no texto, com **laranja** (`destaque`, em `src/styles.css`) só nos detalhes: sacola, selo NOVO, botões de compra.

- **Abertura da home:** um pré-loader de ~2,5 s que termina na foto em tela cheia (só quando a visita começa pela home).
- **Menu solto:** por cima de todas as páginas; some ao rolar para baixo e volta ao rolar para cima.
- **Páginas lado a lado:** Home, Catálogo, Contato, Tamanhos, FAQ e Conta ficam numa fila, e trocar de página arrasta a tela (View Transitions). Cada página guarda a própria rolagem.
- **Último drop:** as peças correm para o lado com a rolagem (GSAP ScrollTrigger).
- **Reduzir movimento:** com a opção ligada no sistema, nada disso anima.

## Publicação (Cloudflare)

O site é um Worker (`pack-loja`) na Cloudflare, no plano grátis (100 mil acessos por dia, sem cobrança se passar). O Nitro monta o build e o `wrangler`, que é dependência do projeto, publica.

**Deploy automático:** a cada envio para a `main`, o [CI/CD](../.github/workflows/README.md#cd-do-site-cloudflare) testa, monta e publica. Se algo falha, fica no ar a versão anterior.

| O quê                                  | Onde                                                       |
| -------------------------------------- | ---------------------------------------------------------- |
| Nome, compatibilidade e `PACK_API_URL` | `wrangler.jsonc` (no git)                                  |
| `PACK_BFF_CHAVE`                       | Segredo na Cloudflare, igual ao `pack-bff-chave` do Google |
| `CLOUDFLARE_API_TOKEN` e `_ACCOUNT_ID` | Segredo e variável do GitHub, para o deploy                |

```bash
npm run build && npx wrangler dev        # roda o build como na Cloudflare (http://localhost:8787)
npx wrangler secret put PACK_BFF_CHAVE   # grava o segredo, sem mostrar
npx wrangler tail                        # logs do site no ar
npx wrangler rollback                    # volta para a versão anterior
```

**Cuidados:** a `compatibility_date` do `wrangler.jsonc` não pode passar da que o `wrangler` instalado suporta. A chave do IP precisa ser igual na Cloudflare e no Google; trocou num, troque no outro.

## Buscadores e compartilhamento

As metatags saem de `src/lib/metadata.ts`: o `__root` põe as de todas as páginas, e cada página troca as dela.

| O quê            | Onde                                                                                                                   |
| ---------------- | ---------------------------------------------------------------------------------------------------------------------- |
| Ícone da aba     | `public/favicon.svg`, `favicon.ico` e `apple-touch-icon.png`: o "P." da Anton, branco sobre preto, com o ponto laranja |
| Prévia do link   | `public/og.png` (1200 × 630); na página de uma peça, o nome, o preço e a foto dela                                     |
| Endereço oficial | `canonical` e `og:url` em todas as páginas, sem a busca (`?q=`)                                                        |
| Preço no Google  | Dados estruturados `schema.org/Product` na página da peça                                                              |
| O que indexar    | `public/robots.txt`, e `noindex` na conta e no painel                                                                  |
| Lista de páginas | `/sitemap.xml`, com as coleções e as peças ativas da API                                                               |

Os ícones e o `og.png` ficam prontos na `public/`, sem gerador. O "P" do `favicon.svg` é o desenho da Anton em `<path>`: para mudar, edite o SVG e gere de novo os PNGs e o `.ico`. Com domínio próprio, troque o `SITE_URL` do `metadata.ts` e o `robots.txt`.

## Segurança

Quem protege os dados é a API: ela confere token, dono, permissão, preço, estoque, cupom e frete em toda chamada. As travas das telas são só experiência de uso. No site:

- token num cookie `httpOnly`, `Secure` e `SameSite=Lax`, nunca no `localStorage`;
- endereço da API e código de `server/` só no servidor (o build proíbe no navegador);
- funções de servidor conferem a entrada e só chamam caminhos `/api/v1/`;
- erros 5xx da API viram mensagem genérica;
- cabeçalhos de segurança em todas as respostas (`src/server.ts`), com HSTS no HTTPS;
- **CSP com _nonce_** em todas as páginas (`src/start.ts`, `src/lib/csp.ts`): só rodam os scripts marcados. Um endereço externo novo (fonte, imagem, script) precisa entrar no `csp.ts`. Só vale no build: no `npm run dev`, fica de fora.

Cada ataque barrado e a defesa estão no [`docs/SEGURANCA.md`](../docs/SEGURANCA.md).

## Testes e qualidade

```bash
npm test             # 62 testes (Vitest)
npm run typecheck    # TypeScript estrito
npm run lint         # ESLint
npm run format       # Prettier
```

Os testes ficam ao lado do código (`*.test.ts`): a simulação da API, o cálculo do checkout, a tradução da API para as telas, as tabelas do painel e os metadados. O CI roda tudo e o build a cada envio.

## Pendências

**Próximos, nesta ordem:**

1. [x] **Etiqueta no sandbox:** compra, impressão, rastreio e cancelamento testados em 2026-12-05.
2. [x] **Melhor Envio de produção:** ligado em 2026-12-05 (etapa `frete` do `setup.sh`).
3. [ ] **Chave Pix no Mercado Pago (o dono):** cadastrar uma chave Pix na conta de produção, pelo app do Mercado Pago. Hoje a conta não oferece Pix (só cartões, saldo e boleto). Depois, conferir se o Pix aparece em `/v1/payment_methods`.
4. [ ] **Compra de teste do pagamento no computador:** com um comprador de teste do Mercado Pago (ver `AGENTS.md`, "Pagamento na prática").

**Ao abrir a loja de verdade**, tudo junto:

- [ ] trocar as 10 peças da demonstração (hoje com estoque 0, de propósito) pelas reais, com peso, medidas e estoque;
- [ ] revisar os textos de demonstração (FAQ, termos, privacidade, promoções da home, em `src/data`);
- [ ] domínio próprio: no site (`SITE_URL` e `robots.txt`), na API (`SITE_URL`) e no Resend (`EMAIL_REMETENTE`);
- [ ] testar o fluxo de uma compra real na produção;
- [ ] todos os dados do remetente da etiqueta (`REMETENTE_*` no `.env.prod`, etapa `frete`): o CNPJ da loja no lugar do CPF, o telefone (hoje o de exemplo) e o endereço. Com CNPJ, conferir se o envio passa a pedir nota fiscal.

## Documentação

Os diagramas do site ficam em [`docs/frontend/`](../docs/frontend/), na raiz do projeto:

- [`estrutura-pastas.svg`](../docs/frontend/estrutura-pastas.svg): as pastas e o que fica em cada uma;
- [`rotas.svg`](../docs/frontend/rotas.svg): cada página, com a URL, o arquivo e de onde vêm os dados;
- [`fluxo.svg`](../docs/frontend/fluxo.svg): o código de uma compra, etapa por etapa.

São gerados por scripts em `docs/frontend/geradores/` (fora do git). O código do `fluxo.svg` é copiado à mão no `gen_fluxo.py`: mudou o código, atualize o script e gere de novo.
