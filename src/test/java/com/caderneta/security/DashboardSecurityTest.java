package com.caderneta.security;

import com.br.azevedo.exception.BusinessException;
import com.caderneta.config.SecurityHeadersFilter;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.repository.IFaturaRecuperadaRepository;
import com.caderneta.repository.IFaturaRepository;
import com.caderneta.repository.IReceitaRepository;
import com.caderneta.service.impl.DashboardServiceImpl;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class DashboardSecurityTest {

    @Mock
    private IFaturaRepository faturaRepository;

    @Mock
    private IFaturaRecuperadaRepository faturaRecuperadaRepository;

    @Mock
    private IReceitaRepository receitaRepository;

    @InjectMocks
    private DashboardServiceImpl dashboardService;

    @Test
    @DisplayName("API8:2023 - SecurityHeadersFilter deve injetar cabeçalhos defensivos e no-store em /v1/")
    void deveInjetarSecurityHeadersNoBff() throws Exception {
        var filter = new SecurityHeadersFilter();
        var request = new MockHttpServletRequest("GET", "/v1/dashboard/user@test.com/summary");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertEquals("DENY", response.getHeader("X-Frame-Options"));
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"));
        assertNotNull(response.getHeader("Permissions-Policy"));
        assertTrue(response.getHeader("Cache-Control").contains("no-store"));
        assertEquals("no-cache", response.getHeader("Pragma"));
    }

    @Test
    @DisplayName("API4:2023 - Deve rejeitar parâmetros ano/mes fora da faixa permitida")
    void deveRejeitarPeriodoInvalido() {
        var headers = new HeaderInfoDTO("tx-sec", "Bearer token");

        assertThrows(BusinessException.class,
                () -> dashboardService.getDashboardSummary("user@test.com", 99, 2026, headers));
        assertThrows(BusinessException.class,
                () -> dashboardService.getDashboardSummary("user@test.com", 10, 1800, headers));
    }
}
