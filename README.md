# caderneta-dashboard-services

[![CI - Build e Test](https://github.com/sironAzevedo/caderneta-dashboard-services/actions/workflows/deployment-ci.yml/badge.svg)](https://github.com/sironAzevedo/caderneta-dashboard-services/actions/workflows/deployment-ci.yml)
![Unit & Security Tests](https://img.shields.io/badge/tests-21%20passing-brightgreen)
![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)
![WebFlux](https://img.shields.io/badge/Spring-WebClient%20%2B%20Resilience4j-6DB33F)
![Docker](https://img.shields.io/badge/Docker-Multi--Arch-2496ED?logo=docker&logoColor=white)

BFF (**Backend for Frontend**) reativo responsável por agregar, consolidar e enriquecer os dados financeiros de **receitas**, **despesas/faturas** e **relatórios exportáveis (PDF/CSV)** para o frontend **Finance Zen / Caderneta**.

---

## Objetivo

Eliminar múltiplas chamadas orquestradas no cliente e fornecer respostas prontas para renderização no Dashboard e em Relatórios com:
- **Agregação Reativa Paralela**: utiliza `WebClient` + `Mono.zip` para consultar `fatura-service` e `receita-service` simultaneamente com baixa latência.
- **Consolidação Real de Fluxo de Caixa**: calcula `Receita total`, `Despesa total`, `Saldo`, `Impacto na receita total (%)` e `evolucaoMensal` (receitas vs despesas ao longo dos 12 meses).
- **Resiliência & Degradação Graciosa**: `Resilience4j` (Retry + Circuit Breaker) e fallback seguro em `ReceitaClient` para manter o Dashboard funcional mesmo se algum downstream oscilar.
- **Exportação de Relatórios**: geração de relatórios consolidados por ano em **PDF** e **CSV**.
- **Segurança OWASP**: validação JWT via `commons-security`, propagação de `Authorization` e `transactionid`, validação estrita de parâmetros de período (`ano`/`mes`) e `SecurityHeadersFilter`.

---

## Arquitetura do Sistema

```mermaid
flowchart LR
    FE["Frontend Web\n(finance-zen-76)"] -->|Bearer JWT + transactionid| BFF["caderneta-dashboard-services\n(BFF Spring Boot 3.4 :8003)"]

    BFF -->|WebClient + Resilience4j| FAT["fatura-service\n(:8081 /v1/fatura*)"]
    BFF -->|WebClient + Fallback| REC["receita-service\n(:8085 /v1/receita)"]
    BFF -->|Cache & Sessão| REDIS[("Redis\n(:6379)")]
    BFF -->|JWT Signing Key| SSM["AWS SSM\n(commons-security)"]
    BFF -.->|Logs JSON Estruturados| LOKI["Promtail -> Loki -> Grafana"]
```

### Estrutura Interna (SOLID)

```mermaid
flowchart TD
    CTRL["Controllers\nDashboardController / DashboardFaturaController"] --> SVC["Services\nDashboardServiceImpl / DashboardFaturaServiceImpl"]
    SVC --> REPO["Repositories\nFaturaRepository / ReceitaRepository"]
    REPO --> CLI["Reactive Clients (WebClient)\nFaturaClient / FaturaRecuperadaClient / ReceitaClient"]
    SVC --> EXP["ReportExportService\n(PDF / CSV)"]
```

---

## Endpoints Principais

### Dashboard Consolidado (`/v1/dashboard`)
| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/v1/dashboard/{email}/summary?mes=12&ano=2026` | Resumo completo do Dashboard (KPIs de receita/despesa/saldo, evolução mensal 12m, top categorias e status de onboarding) |

### Faturas & Relatórios (`/v1/dashboard/fatura`)
| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/v1/dashboard/fatura/{email}/summary?mes=12&ano=2026` | Resumo operacional de faturas do período |
| `GET` | `/v1/dashboard/fatura/{email}/reports/{ano}` | Dados analíticos consolidados para a tela de Relatórios |
| `GET` | `/v1/dashboard/fatura/{email}/reports/{ano}/export?format=pdf\|csv` | Exportação do relatório anual em PDF ou CSV |

---

## Executando Localmente

### Pré-requisitos
- Java 21 (Temurin)
- `fatura-service` (`:8081`), `receita-service` (`:8085`) e Redis (`:6379`) em execução
- Credenciais em `/Users/siron/.m2/settings.xml` para as libs internas (`commons-utils`, `commons-security`)

### 1. Build e Testes
```bash
./mvnw clean package -s /Users/siron/.m2/settings.xml -Dmaven.repo.local=/Users/siron/.m2/repository/java-17
```

Para executar apenas a suíte de testes (**21 testes** unitários, contexto Spring e segurança OWASP):
```bash
./mvnw test -s /Users/siron/.m2/settings.xml -Dmaven.repo.local=/Users/siron/.m2/repository/java-17
```

### 2. Executar via Docker Local (`app-network`)
```bash
# 1. Construa a imagem
docker build -t caderneta-dashboard-services:local .

# 2. Suba o container na rede compartilhada
docker run -d \
  --name dashboard-bff \
  --network app-network \
  -p 8003:8080 \
  -e PORT=8080 \
  -e API_FATURAS_URL=http://fatura-services:8080/v1/fatura \
  -e API_FATURAS_RECUPERADAS_URL=http://fatura-services:8080/v1/fatura-recuperada \
  -e API_RECEITAS_URL=http://receita-service:8080/v1/receita \
  -e REDIS_HOST=redis-server \
  -e REDIS_PORT=6379 \
  -e REDIS_PASSWORD=<sua-senha-redis> \
  -e AWS_SERVICES=ssm \
  -e AWS_ACCESS_KEY=<sua-aws-key> \
  -e AWS_SECRET_KEY=<sua-aws-secret> \
  -e SECURITY_ENABLE=true \
  caderneta-dashboard-services:local
```

Verifique a saúde da aplicação em `http://localhost:8003/actuator/health`.

---

## Segurança & Fluxo de Deploy (CI/CD GitFlow)

- Relatório completo de testes OWASP API Top 10 disponível em [`docs/SECURITY_TESTS.md`](./docs/SECURITY_TESTS.md).
- Pipeline GitHub Actions padronizado com deploy **Zero Downtime** na VPS e rollback automático:

```mermaid
flowchart LR
    F["feature/*"] -->|"[CI] Build, Test & PR"| D["develop"]
    D -->|"[DEVELOP] Calcula próx. versão 1.0.X\nCria branch + PR"| R["release/1.0.X"]
    R -->|"[RELEASE] Build Maven + Docker Multi-Arch\nPush Docker Hub + PR"| M["main"]
    M -->|"[PROD] Staging Check -> Swap (:8003)\nHealth Check + Tag v1.0.X"| VPS["Produção VPS\n(Zero Downtime)"]
    VPS -.->|"[ROLLBACK] Issue label 'rollback'\nou workflow_dispatch"| VPS
```

### Secrets necessários no GitHub
- `GH_TOKEN`, `DOCKER_USER`, `DOCKER_PASS`, `REPO_DOCKER`
- `VPS_HOST`, `VPS_USERNAME`, `VPS_SSH_PRIVATE_KEY`
- `APP_SECRETS` (JSON com credenciais de Redis e AWS)

---

## Documentação para Agentes de IA
Este projeto mantém sua memória arquitetural viva em [`memory.md`](./memory.md) e diretrizes em [`AGENTS.md`](./AGENTS.md). Qualquer agente de IA deve acionar `.agents/skills/read-memory/SKILL.md` antes de atuar no código.
