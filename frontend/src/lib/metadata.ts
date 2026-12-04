import type { Product } from "@/data";

/**
 * Endereço oficial do site: o canonical, o og:url, as imagens de compartilhamento e o sitemap saem
 * dele. Com um domínio próprio, troque aqui e no public/robots.txt.
 */
export const SITE_URL = "https://pack-loja.pack-frontend.workers.dev";

/** Imagem de compartilhamento padrão (public/og.png, 1200 × 630). */
export const IMAGEM_PADRAO = `${SITE_URL}/og.png`;

/** Caminho do site ("/produto/1") ou endereço completo → endereço completo. */
export function enderecoAbsoluto(caminho: string): string {
  if (/^https?:\/\//.test(caminho)) return caminho;
  return `${SITE_URL}${caminho.startsWith("/") ? "" : "/"}${caminho}`;
}

/**
 * Título e metatags de uma página (aba do navegador, buscadores e prévia nas redes sociais).
 * robots: "noindex, nofollow" nas páginas que não devem aparecer no Google (login, conta e painel).
 * imagem: a foto da prévia do link (sem ela, vale a padrão do __root). tipo: "product" na peça.
 */
export function pageHead(
  title: string,
  description: string,
  opcoes: { robots?: string; imagem?: string; tipo?: string } = {},
) {
  const imagem = opcoes.imagem ? enderecoAbsoluto(opcoes.imagem) : undefined;
  return {
    meta: [
      { title: `${title} — PACK` },
      { name: "description", content: description },
      { property: "og:title", content: `${title} — PACK` },
      { property: "og:description", content: description },
      { property: "og:type", content: opcoes.tipo ?? "website" },
      { name: "twitter:card", content: "summary_large_image" },
      ...(imagem
        ? [
            { property: "og:image", content: imagem },
            { property: "og:image:alt", content: title },
            { name: "twitter:image", content: imagem },
          ]
        : []),
      ...(opcoes.robots ? [{ name: "robots", content: opcoes.robots }] : []),
    ],
  };
}

/**
 * Metatags do <head> que valem para todas as páginas (o __root): nome do site, idioma, a imagem
 * padrão e o endereço oficial da página aberta (canonical e og:url, sem a busca "?..."). As páginas
 * trocam o que quiserem: a tag da página vale mais que a do __root.
 */
export function headDoSite(caminho: string) {
  const endereco = enderecoAbsoluto(caminho);
  return {
    meta: [
      { property: "og:site_name", content: "PACK" },
      { property: "og:locale", content: "pt_BR" },
      { property: "og:url", content: endereco },
      // sem og:image:width/height: a foto de uma peça (que troca a imagem) tem outro tamanho
      { property: "og:image", content: IMAGEM_PADRAO },
      { property: "og:image:alt", content: "PACK — roupas de treino e casual" },
      { name: "twitter:image", content: IMAGEM_PADRAO },
      { name: "theme-color", content: "#070707" },
    ],
    links: [
      { rel: "canonical", href: endereco },
      { rel: "icon", href: "/favicon.ico", sizes: "48x48" },
      { rel: "icon", href: "/favicon.svg", type: "image/svg+xml" },
      { rel: "apple-touch-icon", href: "/apple-touch-icon.png" },
    ],
  };
}

/**
 * JSON para dentro de um <script> da página: o "<" vira <, para um texto da peça com
 * "</script>" não fechar a tag e virar HTML (o JSON continua igual para quem o lê).
 */
export function jsonNaPagina(dados: unknown): string {
  return JSON.stringify(dados).replace(/</g, "\\u003c");
}

/** Dados estruturados da peça (schema.org/Product): o Google pode mostrar o preço e a foto na busca. */
export function dadosDoProduto(product: Product) {
  const disponivel = Object.values(product.stock ?? {}).some((qtd) => qtd > 0);
  return {
    "@context": "https://schema.org",
    "@type": "Product",
    name: product.name,
    ...(product.description ? { description: product.description } : {}),
    image: (product.images.length ? product.images : [product.image])
      .filter(Boolean)
      .map(enderecoAbsoluto),
    brand: { "@type": "Brand", name: "PACK" },
    offers: {
      "@type": "Offer",
      url: enderecoAbsoluto(`/produto/${product.id}`),
      priceCurrency: "BRL",
      price: product.price.toFixed(2),
      availability:
        disponivel && product.active !== false
          ? "https://schema.org/InStock"
          : "https://schema.org/OutOfStock",
    },
  };
}
