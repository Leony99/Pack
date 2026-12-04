import { enderecoAbsoluto } from "./metadata";

/** Páginas fixas da vitrine (conta, painel, carrinho e pedidos ficam de fora, como no robots.txt). */
export const PAGINAS_FIXAS = [
  "/",
  "/catalogo",
  "/newsletter",
  "/suporte/contato",
  "/suporte/faq",
  "/suporte/tamanhos",
  "/politicas/envio",
  "/politicas/troca",
  "/politicas/privacidade",
  "/politicas/termos",
];

export type PaginaDoSitemap = { caminho: string; atualizadoEm?: string };

const escapar = (texto: string) =>
  texto.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

/** Monta o XML do sitemap (sitemaps.org) a partir dos caminhos e da data de cada um, quando há. */
export function montarSitemap(paginas: PaginaDoSitemap[]): string {
  const urls = paginas.map(({ caminho, atualizadoEm }) => {
    const data = atualizadoEm ? `<lastmod>${atualizadoEm.slice(0, 10)}</lastmod>` : "";
    return `<url><loc>${escapar(enderecoAbsoluto(caminho))}</loc>${data}</url>`;
  });
  return `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${urls.join("\n")}\n</urlset>\n`;
}
