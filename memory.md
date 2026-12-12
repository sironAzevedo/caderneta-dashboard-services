# Memória Arquitetural e Operacional — `caderneta-dashboard-services` (BFF)

> **Leia este arquivo integralmente antes de realizar qualquer alteração e atualize-o ao concluir novas funcionalidades, integrações ou correções relevantes.**

---

## 1. Propósito
BFF (Backend for Frontend) Java 21 / Spring Boot 3.4.5 responsável por agregar e consolidar dados do ecossistema **Finance Zen / Caderneta** para o Dashboard, Faturas e Relatórios (exportação PDF/CSV), utilizando chamadas reativas paralelas (`WebClient` + `Mono.zip`) com Retry e Circuit Breaker (`Resilience4j`).

## 2. Integrações Downstream (`integration.api.*`)
| Chave | Variável de Ambiente | Destino Prod (`app-network`) | Papel |
|---|---|---|---|
| `fatura` | `API_FATURAS_URL` | `http://fatura-services:8080/v1/fatura` | Categorias e faturas cadastradas |
| `fatura-recuperada` | `API_FATURAS_RECUPERADAS_URL` | `http://fatura-services:8080/v1/fatura-recuperada` | Evolução mensal, resumo por categoria e faturas do mês |
| `receita` | `API_RECEITAS_URL` | `http://receita-service:8080/v1/receita` | Resumo anual de receitas (`/{email}/resumo-anual?ano=YYYY`), alimenta `Receita total`, `Impacto na receita total (%)`, `Saldo` e `evolucaoMensal.salary` |

## 3. Segurança & Hardening (OWASP API Top 10)
- `commons-security` (JWT Bearer + AWS SSM + Redis cache) + propagação de `Authorization` e `transactionid`.
- `SecurityHeadersFilter`: injeta `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy` e `Cache-Control: no-store` em `/v1/**`.
- Validação de período (`ano`: 2000..2100, `mes`: 0..12) em `DashboardServiceImpl`.
- `application.yml`: `server.error.include-stacktrace: never`, `management.endpoints.web.exposure.include: health`, `show-details: never`.
- Fallback resiliente no `ReceitaClient`: se o `receita-service` estiver indisponível, o Dashboard degrada graciosamente com `ReceitaResumoAnualResponse.empty(ano)` sem quebrar a tela.

## 4. Testes & Build
- Executar suíte completa: `./mvnw test -s /Users/siron/.m2/settings.xml -Dmaven.repo.local=/Users/siron/.m2/repository/java-17` (21 testes: unitários, contexto Spring e segurança OWASP em `DashboardSecurityTest`).
- Relatório de segurança: [`docs/SECURITY_TESTS.md`](./docs/SECURITY_TESTS.md).
