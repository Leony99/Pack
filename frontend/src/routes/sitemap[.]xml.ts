import { createFileRoute } from "@tanstack/react-router";

import { getCollections, getProducts } from "@/lib/api";
import { montarSitemap, PAGINAS_FIXAS, type PaginaDoSitemap } from "@/lib/sitemap";

/**
 * /sitemap.xml: a lista de páginas para os buscadores, com as peças ativas e as coleções da API.
 * Se a API não responder, sai só com as páginas fixas (o buscador volta depois).
 */
export const Route = createFileRoute("/sitemap.xml")({
  server: {
    handlers: {
      GET: async () => {
        const paginas: PaginaDoSitemap[] = PAGINAS_FIXAS.map((caminho) => ({ caminho }));
        try {
          const [produtos, colecoes] = await Promise.all([getProducts(), getCollections()]);
          for (const c of colecoes) {
            paginas.push({ caminho: `/colecao/${encodeURIComponent(c.tag)}` });
          }
          for (const p of produtos) {
            paginas.push({
              caminho: `/produto/${encodeURIComponent(p.id)}`,
              atualizadoEm: p.createdAt,
            });
          }
        } catch (erro) {
          console.error("sitemap: catálogo indisponível", erro);
        }
        return new Response(montarSitemap(paginas), {
          headers: {
            "content-type": "application/xml; charset=utf-8",
            // uma hora no cache: o sitemap não precisa chamar a API a cada visita do buscador
            "cache-control": "public, max-age=3600",
          },
        });
      },
    },
  },
});
