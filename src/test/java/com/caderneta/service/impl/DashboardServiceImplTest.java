package com.caderneta.service.impl;

import com.caderneta.model.CategoriaResponse;
import com.caderneta.model.DashboardResponse;
import com.caderneta.model.ExternalEvolucaoMensalResponse;
import com.caderneta.model.FaturaListUserResponse;
import com.caderneta.model.FaturaResponse;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ProximasFaturasResponse;
import com.caderneta.model.ReceitaResumoAnualResponse;
import com.caderneta.model.ReceitaResumoResult;
import com.caderneta.model.ResumoPorCategoriaDTO;
import com.caderneta.model.enums.ReceitaStatus;
import com.caderneta.repository.IFaturaRecuperadaRepository;
import com.caderneta.repository.IFaturaRepository;
import com.caderneta.repository.IReceitaRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.caderneta.util.Utils.MSG_INICIO_VIDA_FINANCEIRA;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardServiceImplTest {

    private static final HeaderInfoDTO HEADER = new HeaderInfoDTO("tx-123", "Bearer token");
    private static final String EMAIL = "teste@email.com";
    private static final int ANO = 2026;
    private static final int MES = 10;

    @Mock
    private IFaturaRepository faturaRepository;

    @Mock
    private IFaturaRecuperadaRepository faturaRecuperadaRepository;

    @Mock
    private IReceitaRepository receitaRepository;

    @InjectMocks
    private DashboardServiceImpl dashboardService;

    private void stubDespesas1200() {
        List<ExternalEvolucaoMensalResponse> evolucao = List.of(
                new ExternalEvolucaoMensalResponse("OUTUBRO", "1200,00", "1200,00", 2)
        );
        List<ResumoPorCategoriaDTO> resumo = List.of(
                new ResumoPorCategoriaDTO("Alimentação", new BigDecimal("1200.00"), BigDecimal.ZERO)
        );
        FaturaResponse faturaPendente = new FaturaResponse(
                "1", "Supermercado", "1200,00", LocalDate.now(), "N", null, null, "Alimentação", null
        );
        ProximasFaturasResponse proximasFaturas = new ProximasFaturasResponse("1200,00", "1200,00", List.of(faturaPendente));
        List<CategoriaResponse> categorias = List.of(new CategoriaResponse(1, "Alimentação"));
        List<FaturaListUserResponse> faturasUser = List.of(
                new FaturaListUserResponse("1", "Supermercado", "CARTAO", "DEBITO", "ATIVO", "FATURA")
        );

        when(faturaRecuperadaRepository.getEvolucaoMensal(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(evolucao));
        when(faturaRecuperadaRepository.getResumoPorCategoria(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(resumo));
        when(faturaRecuperadaRepository.getFaturasPorMes(anyString(), anyInt(), anyInt(), any(HeaderInfoDTO.class), any()))
                .thenReturn(Mono.just(proximasFaturas));
        when(faturaRepository.getCategoria(anyString(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(categorias));
        when(faturaRepository.getFatura(anyString(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(faturasUser));
    }

    @Test
    @DisplayName("Cenario normal: R$ 3.000 de receita com R$ 1.200 de despesas -> 40,00% comprometimento e R$ 1.800,00 saldo")
    void getDashboardSummary_cenarioNormal_calculaComprometimentoESaldo() {
        stubDespesas1200();

        ReceitaResumoAnualResponse receitaAnual = new ReceitaResumoAnualResponse(
                ANO,
                new BigDecimal("3000.00"),
                BigDecimal.ZERO,
                new BigDecimal("3000.00"),
                new BigDecimal("3000.00"),
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                List.of(new ReceitaResumoAnualResponse.MesResumoResponse(MES, new BigDecimal("3000.00"), BigDecimal.ZERO, 1L))
        );
        when(receitaRepository.getResumoAnual(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(ReceitaResumoResult.disponivel(receitaAnual, ANO)));

        DashboardResponse response = dashboardService.getDashboardSummary(EMAIL, MES, ANO, HEADER);

        assertNotNull(response);
        assertEquals(ReceitaStatus.DISPONIVEL, response.receitaStatus());
        assertTrue(response.hasData());
        assertEquals("R$ 3.000,00", response.statsResponses().get(0).value());
        assertEquals("R$ 1.200,00", response.statsResponses().get(1).value());
        assertEquals("40,00%", response.statsResponses().get(3).value());
        assertEquals("Saldo: R$ 1.800,00", response.statsResponses().get(3).change());
        assertEquals("up", response.statsResponses().get(3).trend());
        assertEquals(new BigDecimal("3000.00"), response.evolucaoMensal().get(0).salary());
    }

    @Test
    @DisplayName("Zero real: R$ 0 de receita com R$ 1.200 de despesas -> DISPONIVEL, R$ 0,00 e impacto Nao calculavel")
    void getDashboardSummary_zeroRealComDespesas_naoExibeZeroPorCento() {
        stubDespesas1200();
        when(receitaRepository.getResumoAnual(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(ReceitaResumoResult.disponivel(ReceitaResumoAnualResponse.empty(ANO), ANO)));

        DashboardResponse response = dashboardService.getDashboardSummary(EMAIL, MES, ANO, HEADER);

        assertNotNull(response);
        assertEquals(ReceitaStatus.DISPONIVEL, response.receitaStatus());
        assertTrue(response.hasData());
        assertEquals("R$ 0,00", response.statsResponses().get(0).value());
        assertEquals("R$ 1.200,00", response.statsResponses().get(1).value());
        assertEquals("Não calculável", response.statsResponses().get(3).value());
        assertEquals("", response.statsResponses().get(3).change());
        assertEquals(BigDecimal.ZERO, response.evolucaoMensal().get(0).salary());
    }

    @Test
    @DisplayName("Falha 503/timeout: receita INDISPONIVEL com R$ 1.200 de despesas -> dashboard parcial sem mascarar como R$ 0")
    void getDashboardSummary_receitaIndisponivel_preservaDespesasESinalizaIndisponibilidade() {
        stubDespesas1200();
        when(receitaRepository.getResumoAnual(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(ReceitaResumoResult.indisponivel()));

        DashboardResponse response = dashboardService.getDashboardSummary(EMAIL, MES, ANO, HEADER);

        assertNotNull(response);
        assertEquals(ReceitaStatus.INDISPONIVEL, response.receitaStatus());
        assertTrue(response.hasData());
        assertEquals("Receita indisponível", response.statsResponses().get(0).value());
        assertEquals("R$ 1.200,00", response.statsResponses().get(1).value());
        assertEquals("Não calculável", response.statsResponses().get(3).value());
        assertEquals("Receita indisponível", response.statsResponses().get(3).change());
        assertNull(response.evolucaoMensal().get(0).salary(), "Ponto de receita no grafico nao deve ser R$ 0 quando indisponivel");
        assertEquals(0, new BigDecimal("1200.00").compareTo(response.evolucaoMensal().get(0).value()));
        assertEquals(1, response.gastosPorCategoria().size());
        assertEquals(1, response.faturasMes().size());
    }

    @Test
    @DisplayName("Recuperacao apos falha: primeira chamada INDISPONIVEL e segunda DISPONIVEL com R$ 3.000")
    void getDashboardSummary_recuperacaoAposFalha_voltaACalcularNormalmente() {
        stubDespesas1200();
        ReceitaResumoAnualResponse receitaRecuperada = new ReceitaResumoAnualResponse(
                ANO,
                new BigDecimal("3000.00"),
                BigDecimal.ZERO,
                new BigDecimal("3000.00"),
                new BigDecimal("3000.00"),
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                List.of(new ReceitaResumoAnualResponse.MesResumoResponse(MES, new BigDecimal("3000.00"), BigDecimal.ZERO, 1L))
        );

        when(receitaRepository.getResumoAnual(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(ReceitaResumoResult.indisponivel()))
                .thenReturn(Mono.just(ReceitaResumoResult.disponivel(receitaRecuperada, ANO)));

        DashboardResponse parcial = dashboardService.getDashboardSummary(EMAIL, MES, ANO, HEADER);
        assertEquals(ReceitaStatus.INDISPONIVEL, parcial.receitaStatus());
        assertEquals("Receita indisponível", parcial.statsResponses().get(0).value());
        assertNull(parcial.evolucaoMensal().get(0).salary());

        DashboardResponse recuperado = dashboardService.getDashboardSummary(EMAIL, MES, ANO, HEADER);
        assertEquals(ReceitaStatus.DISPONIVEL, recuperado.receitaStatus());
        assertEquals("R$ 3.000,00", recuperado.statsResponses().get(0).value());
        assertEquals("40,00%", recuperado.statsResponses().get(3).value());
        assertEquals("Saldo: R$ 1.800,00", recuperado.statsResponses().get(3).change());
        assertEquals(new BigDecimal("3000.00"), recuperado.evolucaoMensal().get(0).salary());
    }

    @Test
    @DisplayName("Primeiro uso: sem faturas e receita DISPONIVEL zerada -> hasData false")
    void getDashboardSummary_semFaturasNemReceitas_retornaHasDataFalse() {
        ProximasFaturasResponse proximasFaturas = new ProximasFaturasResponse("0,00", "0,00", List.of());

        when(faturaRecuperadaRepository.getEvolucaoMensal(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(faturaRecuperadaRepository.getResumoPorCategoria(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(faturaRecuperadaRepository.getFaturasPorMes(anyString(), anyInt(), anyInt(), any(HeaderInfoDTO.class), any()))
                .thenReturn(Mono.just(proximasFaturas));
        when(faturaRepository.getCategoria(anyString(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(faturaRepository.getFatura(anyString(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(receitaRepository.getResumoAnual(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(ReceitaResumoResult.disponivel(ReceitaResumoAnualResponse.empty(ANO), ANO)));

        DashboardResponse response = dashboardService.getDashboardSummary("novo@email.com", 1, ANO, HEADER);

        assertNotNull(response);
        assertEquals(ReceitaStatus.DISPONIVEL, response.receitaStatus());
        assertFalse(response.hasData());
        assertEquals(MSG_INICIO_VIDA_FINANCEIRA, response.messageNotData());
        assertTrue(response.faturasMes().isEmpty());
    }

    @Test
    @DisplayName("Nao confundir indisponibilidade com primeiro uso: sem faturas no mes + receita INDISPONIVEL -> hasData true")
    void getDashboardSummary_semFaturasEReceitaIndisponivel_naoMostraPrimeiroUso() {
        ProximasFaturasResponse proximasFaturas = new ProximasFaturasResponse("0,00", "0,00", List.of());

        when(faturaRecuperadaRepository.getEvolucaoMensal(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(faturaRecuperadaRepository.getResumoPorCategoria(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(faturaRecuperadaRepository.getFaturasPorMes(anyString(), anyInt(), anyInt(), any(HeaderInfoDTO.class), any()))
                .thenReturn(Mono.just(proximasFaturas));
        when(faturaRepository.getCategoria(anyString(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(faturaRepository.getFatura(anyString(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(List.of()));
        when(receitaRepository.getResumoAnual(anyString(), anyInt(), any(HeaderInfoDTO.class)))
                .thenReturn(Mono.just(ReceitaResumoResult.indisponivel()));

        DashboardResponse response = dashboardService.getDashboardSummary("existente@email.com", 1, ANO, HEADER);

        assertNotNull(response);
        assertEquals(ReceitaStatus.INDISPONIVEL, response.receitaStatus());
        assertTrue(response.hasData());
        assertEquals("", response.messageNotData());
    }
}
