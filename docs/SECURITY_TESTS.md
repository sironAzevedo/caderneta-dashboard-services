# Relatório e Playbook de Testes de Segurança — `caderneta-dashboard-services`

> **Referência:** OWASP API Security Top 10 (2023) | **Data:** 2026-12-12

| ID | OWASP | Cenário | Status |
|---|---|---|---|
| **BFF-SEC-01** | API2:2023 | Autenticação JWT Bearer obrigatória via `commons-security` + AWS SSM | **APROVADO** |
| **BFF-SEC-02** | API4:2023 | Validação de faixa `ano` (2000..2100) e `mes` (0..12) em `DashboardServiceImpl` | **CORRIGIDO & TESTADO** |
| **BFF-SEC-03** | API8:2023 | `SecurityHeadersFilter` (`nosniff`, `DENY`, `no-referrer`, `Permissions-Policy`, `Cache-Control: no-store` em `/v1/**`) | **CORRIGIDO & TESTADO** |
| **BFF-SEC-04** | API8:2023 | `server.error.include-stacktrace: never`, `management.endpoints.web.exposure.include: health`, `show-details: never` | **CORRIGIDO** |
| **BFF-SEC-05** | API9:2023 | `SWAGGER_ENABLED=false` em `infra/prod/config.json` | **APROVADO** |
| **BFF-SEC-06** | API10:2023 | Fallback seguro com Circuit Breaker/Retry no `ReceitaClient` sem vazamento de erro downstream | **APROVADO** |

- **Suíte automatizada:** `src/test/java/com/caderneta/security/DashboardSecurityTest.java`
