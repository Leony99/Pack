import { createFileRoute, Link, notFound } from "@tanstack/react-router";
import { queryOptions, useSuspenseQuery } from "@tanstack/react-query";
import { SectionRow } from "@/components/catalog/SectionRow";
import { NotFoundPage } from "@/components/layout/RouteBoundary";
import { ProductGallery } from "@/components/product/ProductGallery";
import { ProductInfo } from "@/components/product/ProductInfo";
import { getProduct, getRelated } from "@/lib/api";
import { dadosDoProduto, jsonNaPagina, pageHead } from "@/lib/metadata";

/** O produto e os relacionados vêm juntos; produto inexistente vira a página 404. */
const productQuery = (id: string) =>
  queryOptions({
    queryKey: ["products", id],
    queryFn: async () => {
      const product = await getProduct(id);
      if (!product) throw notFound();
      return { product, related: await getRelated(id) };
    },
  });

export const Route = createFileRoute("/produto/$id")({
  loader: ({ context, params }) => context.queryClient.ensureQueryData(productQuery(params.id)),
  // a prévia do link mostra a peça (nome, preço e foto), e os dados estruturados levam o preço ao Google
  head: ({ loaderData }) => {
    const product = loaderData?.product;
    if (!product) return pageHead("Produto indisponível", "Confira as peças PACK.");
    const preco = product.price.toLocaleString("pt-BR", { style: "currency", currency: "BRL" });
    const { meta } = pageHead(
      product.name,
      `${product.name} por ${preco}. ${product.description ?? "Confira detalhes, imagens e tamanhos das peças PACK."}`,
      { imagem: product.image, tipo: "product" },
    );
    return {
      meta: [
        ...meta,
        { property: "product:price:amount", content: product.price.toFixed(2) },
        { property: "product:price:currency", content: "BRL" },
      ],
      // dados, e não código: o navegador não roda (a CSP não se aplica a este tipo)
      scripts: [{ type: "application/ld+json", children: jsonNaPagina(dadosDoProduto(product)) }],
    };
  },
  notFoundComponent: NotFoundPage,
  component: ProductPage,
});

/** Página do produto: trilha de navegação, galeria, compra e produtos relacionados. */
function ProductPage() {
  const { id } = Route.useParams();
  const {
    data: { product, related },
  } = useSuspenseQuery(productQuery(id));

  return (
    <div className="min-h-screen bg-background text-foreground">
      <div className="mx-auto max-w-[1400px] px-6 py-10">
        <p className="mb-8 text-xs font-medium tracking-[0.3em] text-muted-foreground">
          <Link to="/" className="cursor-pointer hover:text-foreground">
            PACK
          </Link>
          {" / "}
          <Link
            to="/catalogo/$style/$type"
            params={{ style: product.styles[0], type: product.type }}
            className="cursor-pointer hover:text-foreground"
          >
            {product.type.toUpperCase()}
          </Link>
          {" / "}
          {product.name.toUpperCase()}
        </p>

        {/* grid-cols-1 e minmax(0,1fr): as colunas não crescem com o conteúdo (a faixa de miniaturas
            passava da tela no celular e empurrava a página para o lado) */}
        <div className="grid grid-cols-1 gap-8 md:grid-cols-[80px_minmax(0,1fr)_minmax(0,1fr)] md:gap-10">
          <ProductGallery key={`galeria-${product.id}`} product={product} />
          <ProductInfo key={`compra-${product.id}`} product={product} />
        </div>
      </div>

      <div className="border-t border-border">
        <SectionRow
          eyebrow="VOCÊ TAMBÉM PODE GOSTAR"
          title="PRODUTOS RELACIONADOS"
          items={related}
          viewAllSearch={{ type: product.type }}
        />
      </div>
    </div>
  );
}
