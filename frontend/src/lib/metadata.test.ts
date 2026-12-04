import { describe, expect, it } from "vitest";

import type { Product } from "@/data";
import {
  dadosDoProduto,
  enderecoAbsoluto,
  headDoSite,
  jsonNaPagina,
  pageHead,
  SITE_URL,
} from "./metadata";
import { montarSitemap } from "./sitemap";

const peca: Product = {
  id: "p1",
  name: "Camiseta Essencial",
  price: 89.9,
  image: "https://storage.googleapis.com/fotos/p1.jpg",
  images: ["https://storage.googleapis.com/fotos/p1.jpg", "/imagens/p1-b.jpg"],
  color: "BLACK",
  styles: [],
  type: "camiseta" as Product["type"],
  stock: { P: 0, M: 2 },
};

describe("metadados", () => {
  it("completa caminhos do site e mantém endereços completos", () => {
    expect(enderecoAbsoluto("/produto/1")).toBe(`${SITE_URL}/produto/1`);
    expect(enderecoAbsoluto("og.png")).toBe(`${SITE_URL}/og.png`);
    expect(enderecoAbsoluto("https://x.com/a.jpg")).toBe("https://x.com/a.jpg");
  });

  it("põe o endereço oficial da página e os ícones em todas as páginas", () => {
    const { meta, links } = headDoSite("/catalogo");
    expect(links).toContainEqual({ rel: "canonical", href: `${SITE_URL}/catalogo` });
    expect(meta).toContainEqual({ property: "og:url", content: `${SITE_URL}/catalogo` });
    expect(meta).toContainEqual({ property: "og:image", content: `${SITE_URL}/og.png` });
    expect(links.some((l) => l.href === "/favicon.svg")).toBe(true);
  });

  it("troca a imagem da prévia pela da página, com endereço completo", () => {
    const { meta } = pageHead("Peça", "Descrição", { imagem: "/imagens/p1.jpg", tipo: "product" });
    expect(meta).toContainEqual({ property: "og:image", content: `${SITE_URL}/imagens/p1.jpg` });
    expect(meta).toContainEqual({ property: "og:type", content: "product" });
    expect(
      pageHead("Peça", "Descrição").meta.some((m) => "property" in m && m.property === "og:image"),
    ).toBe(false);
  });

  it("descreve a peça para o Google: preço em reais, fotos completas e disponibilidade", () => {
    const dados = dadosDoProduto(peca);
    expect(dados.offers.price).toBe("89.90");
    expect(dados.offers.priceCurrency).toBe("BRL");
    expect(dados.offers.availability).toBe("https://schema.org/InStock");
    expect(dados.image).toEqual([peca.image, `${SITE_URL}/imagens/p1-b.jpg`]);
    expect(dadosDoProduto({ ...peca, stock: { P: 0 } }).offers.availability).toBe(
      "https://schema.org/OutOfStock",
    );
  });
});

describe("jsonNaPagina", () => {
  it("não deixa um texto fechar a tag <script>", () => {
    const texto = jsonNaPagina({ description: "</script><script>alert(1)</script>" });
    expect(texto).not.toContain("</script>");
    expect(JSON.parse(texto).description).toBe("</script><script>alert(1)</script>");
  });
});

describe("sitemap", () => {
  it("lista os endereços completos, com a data quando há, e escapa o XML", () => {
    const xml = montarSitemap([
      { caminho: "/" },
      { caminho: "/produto/p1", atualizadoEm: "2026-11-18T10:10:11" },
      { caminho: "/colecao/a&b" },
    ]);
    expect(xml).toContain(`<url><loc>${SITE_URL}/</loc></url>`);
    expect(xml).toContain(`<loc>${SITE_URL}/produto/p1</loc><lastmod>2026-11-18</lastmod>`);
    expect(xml).toContain(`${SITE_URL}/colecao/a&amp;b`);
    expect(xml.startsWith('<?xml version="1.0" encoding="UTF-8"?>')).toBe(true);
  });
});
