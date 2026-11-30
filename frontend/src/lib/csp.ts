/**
 * CSP (Content-Security-Policy): a lista que diz ao navegador de onde a página pode carregar cada
 * coisa. Se alguém conseguir pôr um <script> na página (XSS), o navegador não o roda, porque ele não
 * tem o nonce desta resposta.
 *
 * - script-src: só scripts marcados com o nonce, um código aleatório novo a cada página (o
 *   TanStack Start marca os dele, ver router.tsx). Com 'strict-dynamic', os scripts que eles
 *   carregam (os pedaços do site em /assets) também valem; um <script> injetado, não.
 * - style-src: o CSS do site e o das fontes do Google. 'unsafe-inline' fica para os estilos: o
 *   React e o GSAP escrevem style="..." nos elementos (animações, tamanho do título do drop), e
 *   CSS não executa código.
 * - img-src: o próprio site, as fotos do bucket do Google Cloud e as imagens embutidas (data:).
 * - connect-src 'self': o navegador só conversa com o próprio site; a API é chamada pelo
 *   servidor (BFF).
 * - frame-ancestors 'none': ninguém abre a loja dentro de um iframe (clickjacking).
 * - object-src, base-uri e form-action: fecham caminhos antigos de injeção (plugins, troca da
 *   base dos links, formulário que manda dados para outro site).
 */

/** 16 bytes aleatórios em base64: impossível de adivinhar, novo a cada resposta. */
export function gerarNonce(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return btoa(String.fromCharCode(...bytes));
}

export function politicaDeSeguranca(nonce: string): string {
  return [
    "default-src 'self'",
    `script-src 'self' 'nonce-${nonce}' 'strict-dynamic'`,
    "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
    "font-src 'self' https://fonts.gstatic.com",
    "img-src 'self' data: blob: https://storage.googleapis.com",
    "connect-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join("; ");
}
