package com.caderneta.util;

import com.caderneta.model.CategoryIconDTO;
import com.caderneta.model.enums.CategoryIcon;

import java.util.Arrays;
import java.util.List;

public final class Utils {

	private Utils() {
		super();
	}

	public static final String REAL = "R$ ";
	public static final String MSG_INICIO_VIDA_FINANCEIRA = "Comece agora a organizar sua vida financeira";
	public static final List<String> BACKGROUND_COLOR = List.of(
			"#4361ee", "#f72585", "#3f37c9", "#4cc9f0", "#b5179e",
			"#4895ef", "#560bad", "#7209b7", "#b5e48c", "#fca311",
			"#06d6a0", // verde água
			"#ffd166", // amarelo queimado
			"#ef476f", // vermelho coral
			"#118ab2", // azul petróleo
			"#073b4c", // azul marinho escuro
			"#ff6f61", // coral suave
			"#9b5de5", // roxo vivo
			"#00bbf9", // azul claro vibrante
			"#00f5d4", // verde neon
			"#8338ec", // violeta intenso
			"#ffbe0b",  // amarelo ouro
			"#1f77b4", // azul clássico
			"#ff7f0e", // laranja forte
			"#2ca02c", // verde vibrante
			"#d62728", // vermelho escuro
			"#9467bd", // roxo médio
			"#8c564b", // marrom
			"#e377c2", // rosa suave
			"#7f7f7f", // cinza neutro
			"#bcbd22", // verde oliva
			"#17becf", // azul petróleo claro
			"#f4a261", // laranja areia
			"#264653"  // azul profundo
	);

	public static final List<CategoryIconDTO> GESTAO_CATEGORIA =
			Arrays.stream(CategoryIcon.values())
					.map(c -> new CategoryIconDTO(
							c.getCategoryName(),
							c.getIconName(),
							c.getColor(),
							c.getBg(),
							c.getBorderHover()
					))
					.toList();
}
