// Configuração do TanStack Start, com dois middlewares que rodam em toda requisição, nesta ordem:
// - cspMiddleware: gera o nonce da resposta, passa para o router (router.tsx marca os scripts do
//   TanStack Start com ele) e põe a CSP na resposta (ver lib/csp.ts). Só no build: no npm run dev,
//   o Vite põe na página scripts sem nonce (a recarga ao salvar), e a CSP os bloquearia;
// - errorMiddleware: pega o erro inesperado e responde com a página de erro 500. Erros com
//   statusCode (como o "não encontrado") seguem adiante, para as rotas mostrarem a própria página.
import { createStart, createMiddleware } from "@tanstack/react-start";

import { gerarNonce, politicaDeSeguranca } from "./lib/csp";
import { renderErrorPage } from "./lib/error-page";

const cspMiddleware = createMiddleware().server(async ({ next }) => {
  if (import.meta.env.DEV) return next({ context: { nonce: undefined as string | undefined } });
  const nonce = gerarNonce();
  const resultado = await next({ context: { nonce } });
  // só as páginas: os outros tipos (JSON das funções de servidor, arquivos) não rodam scripts
  const tipo = resultado.response.headers.get("content-type") ?? "";
  if (tipo.includes("text/html")) {
    resultado.response.headers.set("Content-Security-Policy", politicaDeSeguranca(nonce));
  }
  return resultado;
});

const errorMiddleware = createMiddleware().server(async ({ next }) => {
  try {
    return await next();
  } catch (error) {
    if (error != null && typeof error === "object" && "statusCode" in error) {
      throw error;
    }
    console.error(error);
    return new Response(renderErrorPage(), {
      status: 500,
      headers: { "content-type": "text/html; charset=utf-8" },
    });
  }
});

export const startInstance = createStart(() => ({
  requestMiddleware: [cspMiddleware, errorMiddleware],
}));
