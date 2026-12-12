package com.caderneta.service.impl;

import com.br.azevedo.utils.MoedaUtils;
import com.caderneta.model.CategoriaResponse;
import com.caderneta.model.DashboardResponse;
import com.caderneta.model.EvolucaoMensalResponse;
import com.caderneta.model.ExternalEvolucaoMensalResponse;
import com.caderneta.model.FaturaListUserResponse;
import com.caderneta.model.FaturaResponse;
import com.caderneta.model.GastosCategoriaResponse;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ProximasFaturasResponse;
import com.caderneta.model.ReceitaResumoAnualResponse;
import com.caderneta.model.ResumoPorCategoriaDTO;
import com.caderneta.model.SetupBeginResponse;
import com.caderneta.model.StatsResponse;
import com.caderneta.model.enums.CategoryIcon;
import com.caderneta.model.enums.MesEnum;
import com.caderneta.repository.IFaturaRecuperadaRepository;
import com.caderneta.repository.IFaturaRepository;
import com.caderneta.repository.IReceitaRepository;
import com.caderneta.service.IDashboardService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.caderneta.util.Utils.BACKGROUND_COLOR;
import static com.caderneta.util.Utils.GESTAO_CATEGORIA;
import static com.caderneta.util.Utils.MSG_INICIO_VIDA_FINANCEIRA;
import static com.caderneta.util.Utils.REAL;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements IDashboardService {

	private static final BigDecimal CEM = BigDecimal.valueOf(100);
	private static final BigDecimal IMPACTO_ALERTA = BigDecimal.valueOf(80);
	private static final BigDecimal IMPACTO_SAUDAVEL = BigDecimal.valueOf(70);

	private final IFaturaRepository faturaRepository;
	private final IFaturaRecuperadaRepository faturaRecuperadaRepository;
	private final IReceitaRepository receitaRepository;

	@Override
	public DashboardResponse getDashboardSummary(String email, int mes, int ano, HeaderInfoDTO headerInfo) {
		if (ano < 2000 || ano > 2100) {
			throw new com.br.azevedo.exception.BusinessException("Ano inválido. Informe um valor entre 2000 e 2100.");
		}
		if (mes < 0 || mes > 12) {
			throw new com.br.azevedo.exception.BusinessException("Mês inválido. Informe um valor entre 0 e 12.");
		}

		Mono<List<ExternalEvolucaoMensalResponse>> evolucaoMensal = faturaRecuperadaRepository.getEvolucaoMensal(email, ano, headerInfo);
		Mono<List<ResumoPorCategoriaDTO>> resumoPorCategoria = faturaRecuperadaRepository.getResumoPorCategoria(email, ano, headerInfo);
		Mono<ProximasFaturasResponse> faturasAtuaisPendentes = faturaRecuperadaRepository.getFaturasPorMes(email, mes, ano, headerInfo, null);
		Mono<List<CategoriaResponse>> categoriasFaturas = faturaRepository.getCategoria(email, headerInfo);
		Mono<List<FaturaListUserResponse>> faturaByuser = faturaRepository.getFatura(email, headerInfo);
		Mono<ReceitaResumoAnualResponse> resumoReceitas = receitaRepository.getResumoAnual(email, ano, headerInfo);

		return Mono.zip(resumoPorCategoria, evolucaoMensal, faturasAtuaisPendentes, categoriasFaturas, faturaByuser, resumoReceitas)
				.map(tuple -> {
					List<GastosCategoriaResponse> gastosCategoria = fetchAndMapGastos(tuple.getT1());
					List<ExternalEvolucaoMensalResponse> evolucao = tuple.getT2();
					List<FaturaResponse> faturas = tuple.getT3().faturas();
					List<CategoriaResponse> categoriaResponses = tuple.getT4();
					List<FaturaListUserResponse> listUserFatura = tuple.getT5();
					ReceitaResumoAnualResponse receitaAnual = ObjectUtils.defaultIfNull(
							tuple.getT6(), ReceitaResumoAnualResponse.empty(ano));

					List<EvolucaoMensalResponse> evolucaoPorMes = fetchAndMapEvolucao(evolucao, receitaAnual);
					SetupBeginResponse setup = fetchSetup(categoriaResponses, listUserFatura);

					BigDecimal totalReceitas = ObjectUtils.defaultIfNull(receitaAnual.totalGeral(), BigDecimal.ZERO);
					boolean hasData = !CollectionUtils.isEmpty(faturas) || totalReceitas.compareTo(BigDecimal.ZERO) > 0;

					List<StatsResponse> statsResponses = buildStats(evolucao, receitaAnual);
					List<FaturaResponse> faturasMes = fetchListFaturasPendente(faturas);

					return new DashboardResponse(
							setup,
							hasData,
							!hasData ? MSG_INICIO_VIDA_FINANCEIRA : "",
							statsResponses,
							gastosCategoria.stream().limit(5).toList(),
							evolucaoPorMes,
							faturasMes);
				}).block(Duration.ofSeconds(15));
	}

	private List<FaturaResponse> fetchListFaturasPendente(List<FaturaResponse> faturas) {
		if (CollectionUtils.isEmpty(faturas)) {
			return List.of();
		}
		return faturas.stream()
				.filter(f -> "N".equals(f.pagamentoRealizado()))
				.map(f -> f.withIcon(CategoryIcon.getIconForCategory(f.categoria())))
				.limit(5)
				.toList();
	}

	private List<GastosCategoriaResponse> fetchAndMapGastos(List<ResumoPorCategoriaDTO> gastos) {
		return IntStream.range(0, gastos.size())
				.mapToObj(i -> {
					ResumoPorCategoriaDTO g = gastos.get(i);
					String color = BACKGROUND_COLOR.get(i % BACKGROUND_COLOR.size());
					return new GastosCategoriaResponse(
							g.getCategoria(),
							ObjectUtils.defaultIfNull(g.getPercentualDoSalario(), BigDecimal.ZERO),
							g.getValorTotal(),
							color);
				})
				.toList();
	}

	private List<EvolucaoMensalResponse> fetchAndMapEvolucao(
			List<ExternalEvolucaoMensalResponse> evolucao,
			ReceitaResumoAnualResponse receitaAnual
	) {
		Map<Integer, BigDecimal> receitaPorMes = receitaAnual.meses() == null
				? Map.of()
				: receitaAnual.meses().stream()
				.collect(Collectors.toMap(
						ReceitaResumoAnualResponse.MesResumoResponse::mes,
						ReceitaResumoAnualResponse.MesResumoResponse::totalMes,
						BigDecimal::add
				));

		return evolucao.stream().map(e -> {
			BigDecimal receitaMes = resolveReceitaDoMes(e.mes(), receitaPorMes);
			return new EvolucaoMensalResponse(
					e.mes(),
					MoedaUtils.stringToBigDecimal(e.valorTotal()),
					receitaMes
			);
		}).toList();
	}

	private BigDecimal resolveReceitaDoMes(String mesNome, Map<Integer, BigDecimal> receitaPorMes) {
		if (mesNome == null || receitaPorMes.isEmpty()) {
			return BigDecimal.ZERO;
		}
		try {
			int codigo = MesEnum.fromDescricao(mesNome.trim()).getCodigo();
			return receitaPorMes.getOrDefault(codigo, BigDecimal.ZERO);
		} catch (IllegalArgumentException ex) {
			return BigDecimal.ZERO;
		}
	}

	private SetupBeginResponse fetchSetup(List<CategoriaResponse> categoriaResponses, List<FaturaListUserResponse> listUserFatura) {
		return new SetupBeginResponse(
				CollectionUtils.isEmpty(categoriaResponses),
				GESTAO_CATEGORIA.stream().limit(10).toList(),
				CollectionUtils.isEmpty(listUserFatura)
		);
	}

	private List<StatsResponse> buildStats(
			List<ExternalEvolucaoMensalResponse> evolucao,
			ReceitaResumoAnualResponse receitaAnual
	) {
		// 1. Receita total (integrado ao receita-service)
		BigDecimal receitasTotais = ObjectUtils.defaultIfNull(receitaAnual.totalGeral(), BigDecimal.ZERO);
		BigDecimal receitasRecebidas = ObjectUtils.defaultIfNull(receitaAnual.totalRecebido(), BigDecimal.ZERO);
		String receitaSubtitulo = receitasTotais.compareTo(BigDecimal.ZERO) > 0
				? "Recebido: " + REAL.concat(MoedaUtils.bigDecimalToString(receitasRecebidas))
				: "";

		// 2. Despesas Totais
		BigDecimal totalAno = evolucao.stream()
				.map(vt -> MoedaUtils.stringToBigDecimal(vt.valorTotal()))
				.reduce(BigDecimal.ZERO, BigDecimal::add);

		// 3. Previsão
		BigDecimal previsao = evolucao.stream()
				.map(vt -> MoedaUtils.stringToBigDecimal(vt.previsao()))
				.reduce(BigDecimal.ZERO, BigDecimal::add);

		// 4. Impacto na receita total (% comprometido)
		BigDecimal impactoPercentual = BigDecimal.ZERO;
		String impactoTrend = "neutral";
		String impactoDisplay = "0,00%";
		String impactoChange = "";

		if (receitasTotais.compareTo(BigDecimal.ZERO) > 0) {
			impactoPercentual = totalAno.multiply(CEM).divide(receitasTotais, 2, RoundingMode.HALF_UP);
			impactoDisplay = MoedaUtils.bigDecimalToString(impactoPercentual) + "%";
			BigDecimal saldoLiquido = receitasTotais.subtract(totalAno);
			impactoChange = "Saldo: " + REAL.concat(MoedaUtils.bigDecimalToString(saldoLiquido));

			if (impactoPercentual.compareTo(IMPACTO_ALERTA) > 0) {
				impactoTrend = "down";
			} else if (impactoPercentual.compareTo(IMPACTO_SAUDAVEL) <= 0) {
				impactoTrend = "up";
			}
		}

		return List.of(
				new StatsResponse("Receita total", REAL.concat(MoedaUtils.bigDecimalToString(receitasTotais)), receitaSubtitulo, "DollarSign", receitasTotais.compareTo(BigDecimal.ZERO) > 0 ? "up" : "neutral"),
				new StatsResponse("Despesas Totais", REAL.concat(MoedaUtils.bigDecimalToString(totalAno)), "", "TrendingUp", "neutral"),
				new StatsResponse("Previsão", REAL.concat(MoedaUtils.bigDecimalToString(previsao)), "", "BarChart3", "neutral"),
				new StatsResponse("Impacto na receita total", impactoDisplay, impactoChange, "Calendar", impactoTrend)
		);
	}
}
