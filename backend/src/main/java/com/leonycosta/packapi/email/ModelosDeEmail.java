package com.leonycosta.packapi.email;

import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.order.order.PedidoMudou;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

// Os e-mails da loja, no visual do site: preto e branco, com o laranja só nos detalhes.
//
// HTML montado à mão e com estilos dentro das tags: os apps de e-mail (Gmail, Outlook) ignoram <style> e CSS moderno.
// Todo texto que vem do cliente ou do banco (nome, produto, rastreio) passa pelo HtmlUtils.htmlEscape: um nome como
// "<script>" vira texto, e não código, no e-mail.
@Component
public class ModelosDeEmail {

    private static final String LARANJA = "#f26a1b";
    private static final NumberFormat REAL = NumberFormat.getCurrencyInstance(Locale.of("pt", "BR"));

    private final String site;

    public ModelosDeEmail(@Value("${app.site.url}") String site) {
        this.site = site.replaceAll("/+$", "");
    }

    // ------------------------------------------------------------------ boas-vindas

    public Email boasVindas(String para, String nome) {
        String html = moldura("Boas-vindas",
                paragrafo("Olá, " + esc(primeiroNome(nome)) + ". Sua conta PACK está pronta.")
                        + paragrafo("Na sua conta você acompanha os pedidos, guarda os endereços de entrega e "
                        + "escolhe se quer receber a newsletter com os drops novos.")
                        + botao(site, "VER A LOJA")
                        + pequeno("Não foi você que criou esta conta? Fale com a gente em " + esc(site)
                        + "/suporte/contato."));
        String texto = "Olá, " + primeiroNome(nome) + ". Sua conta PACK está pronta.\n\n"
                + "Na sua conta você acompanha os pedidos, guarda os endereços de entrega e escolhe se quer receber "
                + "a newsletter com os drops novos.\n\n"
                + "Ver a loja: " + site + "\n"
                + "Sua conta: " + site + "/conta\n\n"
                + "Não foi você que criou esta conta? Fale com a gente em " + site + "/suporte/contato.";
        return new Email(para, "PACK — boas-vindas", html, texto);
    }

    // ------------------------------------------------------------------ recuperação de senha

    public Email recuperacaoDeSenha(String para, String nome, String token, long validadeMinutos) {
        String link = site + "/login/redefinir?token=" + token;
        String html = moldura("Nova senha",
                paragrafo("Olá, " + esc(primeiroNome(nome)) + ".")
                        + paragrafo("Recebemos um pedido para criar uma nova senha na sua conta PACK. "
                        + "O link vale por " + validadeMinutos + " minutos e só pode ser usado uma vez.")
                        + botao(link, "CRIAR NOVA SENHA")
                        + pequeno("Não foi você? Ignore este e-mail: a sua senha continua a mesma."));
        String texto = "Olá, " + primeiroNome(nome) + ".\n\n"
                + "Para criar uma nova senha na sua conta PACK, abra o link abaixo. Ele vale por " + validadeMinutos
                + " minutos e só pode ser usado uma vez:\n" + link + "\n\n"
                + "Não foi você? Ignore este e-mail: a sua senha continua a mesma.";
        return new Email(para, "PACK — crie uma nova senha", html, texto);
    }

    // ------------------------------------------------------------------ pedido

    public Email pedido(PedidoMudou p) {
        String numero = numero(p);
        String titulo = p.novo() ? "Pedido recebido" : titulo(p.status());
        String mensagem = p.novo() ? mensagemDoPedidoNovo(p.status()) : mensagem(p.status());
        String link = site + "/conta/pedidos/" + p.id();

        StringBuilder html = new StringBuilder()
                .append(paragrafo("Olá, " + esc(primeiroNome(p.clienteNome())) + "."))
                .append(paragrafo(esc(mensagem)))
                .append(rastreioHtml(p))
                .append(tabelaDeItens(p))
                .append(botao(link, "VER O PEDIDO"));
        String texto = "Olá, " + primeiroNome(p.clienteNome()) + ".\n\n" + mensagem + "\n"
                + rastreioTexto(p) + "\n" + itensTexto(p) + "\nVer o pedido: " + link;
        return new Email(p.clienteEmail(), "PACK — " + titulo + " · pedido " + numero,
                moldura(titulo + " · " + numero, html.toString()), texto);
    }

    // Os 8 primeiros caracteres do id, como a área do cliente mostra
    private static String numero(PedidoMudou p) {
        return "#" + p.id().toString().substring(0, 8).toUpperCase();
    }

    private static String mensagemDoPedidoNovo(OrderStatus status) {
        return status == OrderStatus.PAGO
                ? "Recebemos o seu pedido, e ele já está pago. Avisamos aqui quando ele sair para entrega."
                : "Recebemos o seu pedido. Assim que o pagamento for aprovado, começamos a separar as peças.";
    }

    private static String titulo(OrderStatus status) {
        return switch (status) {
            case AGUARDANDO_PAGAMENTO -> "Aguardando pagamento";
            case PAGO -> "Pagamento aprovado";
            case EM_SEPARACAO -> "Pedido em separação";
            case ENVIADO -> "Pedido enviado";
            case ENTREGUE -> "Pedido entregue";
            case CANCELADO -> "Pedido cancelado";
            case DEVOLVIDO -> "Pedido devolvido";
        };
    }

    private static String mensagem(OrderStatus status) {
        return switch (status) {
            case AGUARDANDO_PAGAMENTO -> "O seu pedido está aguardando o pagamento.";
            case PAGO -> "O pagamento do seu pedido foi aprovado. Agora é com a gente: vamos separar as peças.";
            case EM_SEPARACAO -> "Estamos separando e embalando as peças do seu pedido.";
            case ENVIADO -> "O seu pedido saiu para entrega.";
            case ENTREGUE -> "O seu pedido foi entregue. Bom treino!";
            case CANCELADO -> "O seu pedido foi cancelado. Se ele já estava pago, o valor é estornado.";
            case DEVOLVIDO -> "O seu pedido voltou para a loja, e o valor pago é estornado.";
        };
    }

    private static String rastreioHtml(PedidoMudou p) {
        if (p.status() != OrderStatus.ENVIADO || p.codigoRastreio() == null) return "";
        return paragrafo("Rastreio" + (p.transportadora() == null ? "" : " (" + esc(p.transportadora()) + ")")
                + ": <strong style=\"letter-spacing:1px\">" + esc(p.codigoRastreio()) + "</strong>");
    }

    private static String rastreioTexto(PedidoMudou p) {
        if (p.status() != OrderStatus.ENVIADO || p.codigoRastreio() == null) return "";
        return "Rastreio" + (p.transportadora() == null ? "" : " (" + p.transportadora() + ")") + ": "
                + p.codigoRastreio() + "\n";
    }

    private static String tabelaDeItens(PedidoMudou p) {
        StringBuilder linhas = new StringBuilder();
        for (PedidoMudou.Item i : p.itens()) {
            linhas.append(linha(i.quantidade() + " × " + esc(i.nome()),
                    real(i.precoUnit().multiply(BigDecimal.valueOf(i.quantidade()))), false));
        }
        if (p.frete() != null) linhas.append(linha("Frete", real(p.frete()), false));
        linhas.append(linha("TOTAL", real(p.total()), true));
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"margin:24px 0;border-top:1px solid #111\">" + linhas + "</table>";
    }

    private static String linha(String nome, String valor, boolean destaque) {
        String peso = destaque ? "font-weight:700;" : "";
        String borda = destaque ? "border-top:1px solid #111;" : "border-bottom:1px solid #e5e5e5;";
        return "<tr><td style=\"padding:10px 0;" + borda + peso + "font-size:14px\">" + nome + "</td>"
                + "<td align=\"right\" style=\"padding:10px 0;" + borda + peso + "font-size:14px;white-space:nowrap\">"
                + valor + "</td></tr>";
    }

    private static String itensTexto(PedidoMudou p) {
        StringBuilder t = new StringBuilder();
        for (PedidoMudou.Item i : p.itens()) {
            t.append(i.quantidade()).append(" × ").append(i.nome()).append(" — ")
                    .append(real(i.precoUnit().multiply(BigDecimal.valueOf(i.quantidade())))).append('\n');
        }
        if (p.frete() != null) t.append("Frete — ").append(real(p.frete())).append('\n');
        return t.append("TOTAL — ").append(real(p.total())).append('\n').toString();
    }

    // ------------------------------------------------------------------ peças do HTML

    private static String moldura(String titulo, String conteudo) {
        return "<!doctype html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + esc(titulo)
                + "</title></head><body style=\"margin:0;padding:0;background:#f4f4f2\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"background:#f4f4f2;padding:32px 12px\"><tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"max-width:560px;background:#fff;font-family:Helvetica,Arial,sans-serif;color:#111\">"
                + "<tr><td style=\"background:#111;padding:20px 32px\">"
                + "<span style=\"color:#fff;font-size:22px;font-weight:900;letter-spacing:6px\">PACK</span>"
                + "<span style=\"display:inline-block;width:8px;height:8px;background:" + LARANJA
                + ";margin-left:6px\"></span></td></tr>"
                + "<tr><td style=\"padding:32px\">"
                + "<p style=\"margin:0 0 20px;font-size:11px;letter-spacing:3px;color:" + LARANJA + "\">"
                + esc(titulo.toUpperCase(Locale.ROOT)) + "</p>"
                + conteudo
                + "</td></tr>"
                + "<tr><td style=\"padding:20px 32px;border-top:1px solid #e5e5e5;font-size:11px;color:#777\">"
                + "PACK · Training &amp; Casual Apparel · este é um e-mail automático, não responda.</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    private static String paragrafo(String html) {
        return "<p style=\"margin:0 0 16px;font-size:15px;line-height:1.6\">" + html + "</p>";
    }

    private static String pequeno(String html) {
        return "<p style=\"margin:24px 0 0;font-size:12px;line-height:1.5;color:#777\">" + html + "</p>";
    }

    private static String botao(String link, String texto) {
        return "<p style=\"margin:28px 0 0\"><a href=\"" + esc(link) + "\" style=\"display:inline-block;background:#111;"
                + "color:#fff;text-decoration:none;font-size:12px;font-weight:700;letter-spacing:3px;"
                + "padding:14px 28px\">" + texto + "</a></p>";
    }

    private static String esc(String texto) {
        return texto == null ? "" : HtmlUtils.htmlEscape(texto);
    }

    private static String primeiroNome(String nome) {
        if (nome == null || nome.isBlank()) return "";
        return nome.trim().split("\\s+")[0];
    }

    private static String real(BigDecimal valor) {
        synchronized (REAL) { // NumberFormat não é seguro entre threads
            return REAL.format(valor);
        }
    }
}
