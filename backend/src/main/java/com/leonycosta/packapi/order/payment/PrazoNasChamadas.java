package com.leonycosta.packapi.order.payment;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.leonycosta.packapi.order.shipment.etiqueta.RastreioDasEtiquetas;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// Antes de cada chamada à API (/api/v1/...), dá ao PrazoDePagamento a chance de cancelar os pedidos não pagos no
// prazo (ele mesmo limita a uma conferência a cada 2 min) e ao RastreioDasEtiquetas a de conferir os envios com
// etiqueta (no máximo a cada 30 min). Fica de fora o /actuator: o despertador do Cloud Scheduler
// chama a API a cada 12 min sem tocar no banco, e esta conferência acordaria o Neon.
@Configuration
public class PrazoNasChamadas implements WebMvcConfigurer {

    private final PrazoDePagamento prazo;
    private final RastreioDasEtiquetas rastreio;

    // @Lazy: a configuração do MVC sobe antes dos serviços do banco; os dois só são montados no 1º uso
    public PrazoNasChamadas(@Lazy PrazoDePagamento prazo, @Lazy RastreioDasEtiquetas rastreio) {
        this.prazo = prazo;
        this.rastreio = rastreio;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                prazo.talvezConferir();
                rastreio.talvezConferir();
                return true;
            }
        }).addPathPatterns("/api/v1/**");
    }
}
