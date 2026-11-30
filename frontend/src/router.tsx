import { QueryClient } from "@tanstack/react-query";
import { createRouter } from "@tanstack/react-router";
import { setupRouterSsrQueryIntegration } from "@tanstack/react-router-ssr-query";
import { NotFoundPage, RouteError } from "@/components/layout/RouteBoundary";
import { posicaoDaPagina } from "@/components/layout/navegacao";
import { routeTree } from "./routeTree.gen";

/**
 * As páginas do menu ficam lado a lado (HOME, CATÁLOGO, CONTATO, TAMANHOS, FAQ, ÁREA DO CLIENTE):
 * indo para uma mais à direita, a tela arrasta para a esquerda ("para-frente"); voltando, arrasta
 * para a direita ("para-tras"). Mesmo indo a uma página distante (HOME → CONTATO), o arrasto é de
 * uma página só, para o lado da fila. Dentro da mesma página (ex.: /conta → /conta/pedidos) e nas páginas
 * fora do menu (busca, produto, carrinho...), a troca é sem animação.
 */
function tiposDeTransicao({
  fromLocation,
  toLocation,
}: {
  fromLocation?: { pathname: string };
  toLocation: { pathname: string };
}): string[] | false {
  if (!fromLocation) return false;
  const de = posicaoDaPagina(fromLocation.pathname);
  const para = posicaoDaPagina(toLocation.pathname);
  if (de < 0 || para < 0 || de === para) return false;
  return [para > de ? "para-frente" : "para-tras"];
}

/**
 * Quem lê o contexto da requisição (com o nonce do cspMiddleware), carregado SÓ no servidor.
 * - Import dinâmico, e não no topo do arquivo: o módulo usa o AsyncLocalStorage do Node, que não
 *   existe no navegador. Importado no topo, ele ia junto para a página, e no npm run dev o JavaScript
 *   da página quebrava ("AsyncLocalStorage is not a constructor"). Com import.meta.env.SSR, o build
 *   do navegador nem inclui a linha.
 * - Do @tanstack/start-client-core, e não do @tanstack/react-start: por este, o build criava uma
 *   importação circular e o servidor não subia ("__exportAll is not a function").
 */
const lerContexto = import.meta.env.SSR
  ? (await import("@tanstack/start-client-core")).getGlobalStartContext
  : undefined;

/**
 * O nonce da CSP. No servidor, vem do cspMiddleware (start.ts); no navegador, de um script que o
 * servidor marcou (a propriedade .nonce; o atributo some do HTML depois de a página carregar).
 */
function nonceDaPagina(): string | undefined {
  if (typeof document !== "undefined") {
    return document.querySelector<HTMLScriptElement>("script[nonce]")?.nonce || undefined;
  }
  try {
    return lerContexto?.()?.nonce;
  } catch {
    // fora de uma requisição (ex.: nos testes), não há nonce
    return undefined;
  }
}

/**
 * Cria o router (um por requisição no servidor, um no navegador). O QueryClient vai no contexto
 * para os loaders das rotas carregarem os dados antes de a página aparecer.
 */
export const getRouter = () => {
  const queryClient = new QueryClient();

  const router = createRouter({
    routeTree,
    context: { queryClient },
    // cada página guarda a própria rolagem (a chave é o caminho, não a entrada do histórico): sair
    // da home no meio e voltar a deixa no meio, mesmo por um link; uma página nunca visitada abre no
    // topo. Para voltar ao topo, rola-se para cima ou clica-se no link da própria página (volta-ao-topo.ts)
    scrollRestoration: true,
    getScrollRestorationKey: (location) => location.pathname,
    defaultPreloadStaleTime: 0,
    defaultErrorComponent: RouteError,
    defaultNotFoundComponent: NotFoundPage,
    // Entre as páginas do menu, a página "arrasta" para o lado (View Transitions do navegador;
    // a animação está no styles.css). As outras navegações trocam a página sem animação.
    defaultViewTransition: { types: tiposDeTransicao },
    // o nonce da CSP desta resposta (start.ts): o TanStack Start marca com ele os scripts que põe
    // na página, e o navegador só roda os marcados. No navegador, é lido de um script já marcado.
    ssr: { nonce: nonceDaPagina() },
  });

  // Manda junto com o HTML os dados que o servidor já carregou. Sem isso, o navegador começava com
  // o cache vazio: mostrava "carregando" por um instante e o React acusava diferença na hidratação.
  // Também envolve o app com o QueryClientProvider.
  setupRouterSsrQueryIntegration({ router, queryClient });

  return router;
};
